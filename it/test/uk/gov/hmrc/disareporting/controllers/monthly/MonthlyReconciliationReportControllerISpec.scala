/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.disareporting.controllers.monthly

import com.github.tomakehurst.wiremock.client.WireMock.{status as _, *}
import com.github.tomakehurst.wiremock.http.Fault
import com.github.tomakehurst.wiremock.stubbing.Scenario
import org.mongodb.scala.model.{IndexOptions, Indexes}
import org.mongodb.scala.ObservableFuture
import org.mongodb.scala.bson.Document
import play.api.inject.bind
import play.api.inject.guice.GuiceableModule
import play.api.libs.json.Json
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.disareporting.BaseISpec
import uk.gov.hmrc.http.test.WireMockSupport
import uk.gov.hmrc.disareporting.utils.Constants.*

import java.time.*
import java.util.Base64

class MonthlyReconciliationReportControllerISpec extends BaseISpec with WireMockSupport {

  private val fixedNow = Instant.parse("2050-05-01T00:00:00Z")

  override protected def bindingOverrides: Seq[GuiceableModule] =
    Seq(bind[Clock].toInstance(Clock.fixed(fixedNow, ZoneOffset.UTC)))

  override protected def configOverrides: Map[String, Any] =
    Map(
      "microservice.services.hip.host"                     -> wireMockHost,
      "microservice.services.hip.port"                     -> wireMockPort,
      "microservice.services.disa-returns-submission.host" -> wireMockHost,
      "microservice.services.disa-returns-submission.port" -> wireMockPort,
      internalAuthTokenKey                                 -> "reporting-test-token"
    )

  private val reportPath        = s"/monthly/$testZReference/2026-27/SEP/results"
  private val hipBearerToken    = "Bearer test-bearer"
  private val callerBearerToken = "Bearer test-token"
  private val callbackPath      = "/monthly/Z9876/callbacks/reconciliation/"
  private val callbackAuth =
    "Basic " + encodeBase64("local-hip-user:local-hip-password")
  private val reportingStatusPath = "/disa-returns-submission/monthly/Z9876/reporting-status"
  private val callbackBody =
    """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":"2050-05-19T23:59:59Z","resolvedAt":"2050-05-19T23:59:59Z"}"""

  private def storedPeriods =
    await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(row => (row.zReference, row.taxYear, row.month))

  "GET /monthly/:zReference/:taxYear/:month/results" should {
    "use the HIP bearer token and forward the cursor and limit" in {
      val body = """{"returnResults":[],"nextCursor":"raw-next-cursor"}"""
      stubFor(
        get(urlPathEqualTo(reportPath))
          .withHeader(AUTHORIZATION, equalTo(hipBearerToken))
          .withQueryParam("cursor", equalTo("raw-cursor"))
          .withQueryParam("limit", equalTo("37"))
          .willReturn(aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody(body))
      )

      val request = FakeRequest(GET, s"$reportPath?cursor=raw-cursor&limit=37")
        .withHeaders(AUTHORIZATION -> callerBearerToken)
      val result = route(app, request).get

      status(result) mustBe OK
      contentType(result) mustBe Some(JSON)
      contentAsString(result) mustBe body
      verify(0, getRequestedFor(urlPathEqualTo(reportPath)).withHeader(AUTHORIZATION, equalTo(callerBearerToken)))
    }

    "forward downstream errors and use the default limit without a cursor" in {
      Seq(
        BAD_REQUEST           -> """{"code":"INVALID_CURSOR","message":"INVALID_CURSOR"}""",
        NOT_FOUND             -> """{"code":"REPORT_NOT_FOUND","message":"Report not found"}""",
        INTERNAL_SERVER_ERROR -> """{"code":"INTERNAL_SERVER_ERROR","message":"Internal issue, try again later"}"""
      ).foreach { case (upstreamStatus, body) =>
        stubFor(
          get(urlPathEqualTo(reportPath))
            .withHeader(AUTHORIZATION, equalTo(hipBearerToken))
            .withQueryParam("cursor", absent())
            .withQueryParam("limit", equalTo("200"))
            .willReturn(aResponse().withStatus(upstreamStatus).withHeader(CONTENT_TYPE, JSON).withBody(body))
        )

        val result = route(app, FakeRequest(GET, reportPath)).get

        status(result) mustBe upstreamStatus
        contentType(result) mustBe Some(JSON)
        contentAsString(result) mustBe body
      }
    }

    "retry a transient HIP failure and return the successful response" in {
      val body = """{"returnResults":[],"nextCursor":"after-retry"}"""
      stubFor(
        get(urlPathEqualTo(reportPath))
          .inScenario("HIP transient response")
          .whenScenarioStateIs(Scenario.STARTED)
          .willReturn(aResponse().withStatus(SERVICE_UNAVAILABLE))
          .willSetStateTo("second attempt")
      )
      stubFor(
        get(urlPathEqualTo(reportPath))
          .inScenario("HIP transient response")
          .whenScenarioStateIs("second attempt")
          .willReturn(aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody(body))
      )

      val result = route(app, FakeRequest(GET, reportPath)).get

      status(result) mustBe OK
      contentAsString(result) mustBe body
      verify(2, getRequestedFor(urlPathEqualTo(reportPath)))
    }

    "preserve the final HIP server error response after bounded retries" in {
      val body = """{"code":"HIP_UNAVAILABLE","message":"try later"}"""
      stubFor(
        get(urlPathEqualTo(reportPath))
          .willReturn(aResponse().withStatus(SERVICE_UNAVAILABLE).withHeader(CONTENT_TYPE, JSON).withBody(body))
      )

      val result = route(app, FakeRequest(GET, reportPath)).get

      status(result) mustBe SERVICE_UNAVAILABLE
      contentType(result) mustBe Some(JSON)
      contentAsString(result) mustBe body
      verify(3, getRequestedFor(urlPathEqualTo(reportPath)))
    }

    "return 502 if the connection to HIP fails" in {
      stubFor(get(urlPathEqualTo(reportPath)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)))

      val result = route(app, FakeRequest(GET, reportPath)).get

      status(result) mustBe BAD_GATEWAY
    }
  }

  "GET /monthly/:zReference/callbacks/reconciliation/latest" should {
    val latestCallbackPath = "/monthly"

    "return the latest live callback by fiscal chronology for the normalised reference without calling downstream services" in {
      val expiresAt = Instant.parse("2050-05-19T23:59:59Z")
      // Insert in deliberately non-chronological order: callback arrival time is not the period ordering.
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 4, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2025-26", 12, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2025-26", 3, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z4321", "2026-27", 9, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z2468", "2025-26", 12, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z2468", "2025-26", 3, expiresAt))

      Seq(
        ("z9876", "Z9876", "2026-27", 4),
        ("z4321", "Z4321", "2026-27", 9),
        ("z2468", "Z2468", "2025-26", 3)
      ).foreach {
        case (reference, expectedReference, expectedTaxYear, expectedMonth) =>
          val result = route(
            app,
            FakeRequest(GET, s"$latestCallbackPath/%20$reference%20/callbacks/reconciliation/latest")
          ).get

          status(result) mustBe OK
          contentType(result) mustBe Some(JSON)
          val body = contentAsJson(result)
          (body \ "zReference").as[String] mustBe expectedReference
          (body \ "taxYear").as[String] mustBe expectedTaxYear
          (body \ "month").as[Int] mustBe expectedMonth
          (body \ "status" \ "state").as[String] mustBe "CALLBACK_RECEIVED"
          (body \ "status" \ "date").as[String] mustBe fixedNow.toString
          (body \ "expiresAt").as[String] mustBe "2050-05-19T23:59:59Z"
      }
      storedPeriods.toSet mustBe Set(
        ("Z9876", "2026-27", 4),
        ("Z9876", "2025-26", 12),
        ("Z9876", "2025-26", 3),
        ("Z4321", "2026-27", 9),
        ("Z2468", "2025-26", 12),
        ("Z2468", "2025-26", 3)
      )
      verify(0, getRequestedFor(urlPathMatching("/disa-returns-submission/.*")))
      verify(0, getRequestedFor(urlPathMatching("/monthly/.*")))
    }

    "ignore an expired latest callback and fall back to the latest live one, or return CALLBACK_NOT_FOUND when none is live" in {
      val liveExpiry    = Instant.parse("2050-05-19T23:59:59Z")
      val expiredExpiry = fixedNow
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2025-26", 3, liveExpiry))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 4, expiredExpiry))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z5678", "2026-27", 4, expiredExpiry))
      val expiredStillStored = await(
        reconciliationReportCallbackRepository.collection.find().toFuture()
      ).exists(row => row.zReference == "Z9876" && row.taxYear == "2026-27" && row.month == 4 && row.expiresAt == expiredExpiry)
      expiredStillStored mustBe true

      val fallback = route(app, FakeRequest(GET, "/monthly/Z9876/callbacks/reconciliation/latest")).get
      status(fallback) mustBe OK
      val fallbackBody = contentAsJson(fallback)
      (fallbackBody \ "taxYear").as[String] mustBe "2025-26"
      (fallbackBody \ "month").as[Int] mustBe 3

      Seq(
        "/monthly/Z4321/callbacks/reconciliation/latest",
        "/monthly/Z5678/callbacks/reconciliation/latest"
      ).foreach { path =>
        val result = route(app, FakeRequest(GET, path)).get
        status(result) mustBe NOT_FOUND
        val error = contentAsJson(result)
        (error \ errorCodeField).as[String] mustBe "CALLBACK_NOT_FOUND"
        (error \ errorMessageField).as[String] must not be empty
      }
    }

    "reject invalid references with the route error shape" in {
      val result = route(app, FakeRequest(GET, "/monthly/nope/callbacks/reconciliation/latest")).get
      status(result) mustBe BAD_REQUEST
      val error = contentAsJson(result)
      (error \ errorCodeField).as[String] mustBe "INVALID_Z_REFERENCE"
      (error \ errorMessageField).as[String] must not be empty
    }

    "not expose the removed period-specific lookup route" in {
      status(route(app, FakeRequest(GET, "/monthly/Z9876/callbacks/reconciliation/2026-27/9")).get) mustBe NOT_FOUND
    }
  }

  "POST /monthly/:zReference/callbacks/reconciliation/" should {
    "reject missing or malformed Basic authentication before validating the reference or calling Submission" in {
      val malformed = Seq(
        "Bearer token",
        "Basic !!!",
        "Basic " + encodeBase64("no-colon"),
        "Basic " + Base64.getEncoder.encodeToString(Array(0xff.toByte, 0xfe.toByte))
      )
      (Seq(None) ++ malformed.map(Some(_))).foreach { authorization =>
        val request = authorization.fold(FakeRequest(POST, "/monthly/nope/callbacks/reconciliation/")) { value =>
          FakeRequest(POST, "/monthly/nope/callbacks/reconciliation/").withHeaders(AUTHORIZATION -> value)
        }
        val result = route(app, request).get
        status(result) mustBe UNAUTHORIZED
        contentAsJson(result) mustBe Json.obj(
          errorCodeField    -> unauthorizedCode,
          errorMessageField -> unauthorizedMessage
        )
        header(WWW_AUTHENTICATE, result) mustBe Some("Basic realm=\"disa-reporting\"")
      }
      verify(0, getRequestedFor(urlPathMatching("/disa-returns-submission/monthly/.*/reporting-status")))
    }

    "reject a well-formed wrong credential without looking up the submission" in {
      val invalidCredentials = Seq("local-hip-user:wrong-password", "wrong-user:local-hip-password")
      invalidCredentials.foreach { credentials =>
        val invalid = "Basic " + encodeBase64(credentials)
        val result  = route(app, FakeRequest(POST, callbackPath).withHeaders(AUTHORIZATION -> invalid)).get
        status(result) mustBe FORBIDDEN
        contentAsJson(result) mustBe Json.obj(
          errorCodeField    -> forbiddenCode,
          errorMessageField -> forbiddenMessage
        )
      }
      verify(0, getRequestedFor(urlPathMatching("/disa-returns-submission/monthly/.*/reporting-status")))
    }

    "forward a normalised Z-Reference and the configured raw internal-auth token, then persist the period" in {
      stubFor(
        get(urlEqualTo(reportingStatusPath))
          .withHeader(AUTHORIZATION, equalTo("reporting-test-token"))
          .willReturn(aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody(callbackBody))
      )
      val paddedLowercase     = "/monthly/%20z9876%20/callbacks/reconciliation/"
      val caseInsensitiveAuth = "bAsIc " + callbackAuth.dropWhile(_ != ' ').trim
      val result              = route(app, FakeRequest(POST, paddedLowercase).withHeaders(AUTHORIZATION -> caseInsensitiveAuth)).get
      status(result) mustBe NO_CONTENT
      contentAsString(result) mustBe ""
      verify(1, getRequestedFor(urlEqualTo(reportingStatusPath)).withHeader(AUTHORIZATION, equalTo("reporting-test-token")))
      verify(0, getRequestedFor(urlEqualTo(reportingStatusPath)).withHeader(AUTHORIZATION, equalTo(caseInsensitiveAuth)))
      storedPeriods mustBe Seq(("Z9876", "2026-27", 9))
      val stored = await(reconciliationReportCallbackRepository.collection.find().toFuture()).head
      stored.expiresAt mustBe Instant.parse("2050-05-19T23:59:59Z")
      stored.status.date mustBe fixedNow
      val document = await(reconciliationReportCallbackRepository.collection.withDocumentClass[Document]().find().toFuture()).head
      document.contains("simulatedExpiresAt") mustBe false

      val callbackResult = route(
        app,
        FakeRequest(GET, "/monthly/%20z9876%20/callbacks/reconciliation/latest")
      ).get
      status(callbackResult) mustBe OK
      contentType(callbackResult) mustBe Some(JSON)
      val callback = contentAsJson(callbackResult)
      (callback \ "zReference").as[String] mustBe "Z9876"
      (callback \ "taxYear").as[String] mustBe "2026-27"
      (callback \ "month").as[Int] mustBe 9
      (callback \ "status" \ "state").as[String] mustBe "CALLBACK_RECEIVED"
      (callback \ "status" \ "date").as[String] mustBe stored.status.date.toString
      (callback \ "expiresAt").as[String] mustBe "2050-05-19T23:59:59Z"
      verify(1, getRequestedFor(urlEqualTo(reportingStatusPath)))
      verify(0, getRequestedFor(urlPathMatching("/monthly/.*")))
      verify(0, getRequestedFor(urlPathMatching("/disa-returns-submission/test-only/.*")))

      stubFor(
        get(urlEqualTo(reportingStatusPath))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withHeader(CONTENT_TYPE, JSON)
              .withBody(
                """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":"2050-05-19T23:59:59Z","resolvedAt":"2050-05-19T23:59:59Z"}"""
              )
          )
      )
      val refreshed = route(app, FakeRequest(POST, callbackPath).withHeaders(AUTHORIZATION -> callbackAuth)).get
      status(refreshed) mustBe NO_CONTENT
      storedPeriods mustBe Seq(("Z9876", "2026-27", 9))
      val retried = await(reconciliationReportCallbackRepository.collection.find().toFuture()).head
      retried.expiresAt mustBe Instant.parse("2050-05-19T23:59:59Z")

      stubFor(
        get(urlEqualTo(reportingStatusPath))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withHeader(CONTENT_TYPE, JSON)
              .withBody(
                """{"taxYear":"2026-27","month":10,"reportingWindowStart":"2050-05-20T00:00:00Z","reportingWindowEnd":"2050-06-19T23:59:59Z","resolvedAt":"2050-05-19T23:59:59Z"}"""
              )
          )
      )
      val nextPeriod = route(app, FakeRequest(POST, callbackPath).withHeaders(AUTHORIZATION -> callbackAuth)).get
      status(nextPeriod) mustBe NO_CONTENT
      storedPeriods.toSet mustBe Set(("Z9876", "2026-27", 9), ("Z9876", "2026-27", 10))
    }

    "return the specified error for an invalid reference after successful authentication" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      val result = route(app, FakeRequest(POST, "/monthly/nope/callbacks/reconciliation/").withHeaders(AUTHORIZATION -> callbackAuth)).get
      status(result) mustBe BAD_REQUEST
      contentAsJson(result) mustBe Json.obj(
        errorCodeField    -> invalidZReferenceCode,
        errorMessageField -> invalidZReferenceMessage
      )
      verify(0, getRequestedFor(urlPathMatching("/disa-returns-submission/monthly/.*/reporting-status")))
      storedPeriods mustBe Seq(("Z9876", "2026-27", 9))
    }

    "map unsuccessful, malformed, invalid and failed upstream responses to 502 without persisting" in {
      val failures = Seq(
        aResponse().withStatus(UNAUTHORIZED),
        aResponse().withStatus(SERVICE_UNAVAILABLE),
        aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody("{"),
        aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody("""{"taxYear":"bad","month":9,"reportingWindowOpen":false}"""),
        aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody("""{"taxYear":"2026-27","month":9}"""),
        aResponse()
          .withStatus(OK)
          .withHeader(CONTENT_TYPE, JSON)
          .withBody(
            """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":"not-an-instant","resolvedAt":"2050-05-19T23:59:59Z"}"""
          ),
        aResponse()
          .withStatus(OK)
          .withHeader(CONTENT_TYPE, JSON)
          .withBody(
            """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":2537222399,"resolvedAt":"2050-05-19T23:59:59Z"}"""
          ),
        aResponse()
          .withStatus(OK)
          .withHeader(CONTENT_TYPE, JSON)
          .withBody("""{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":"2050-05-19T23:59:59Z"}"""),
        aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)
      )
      failures.foreach { upstream =>
        stubFor(get(urlEqualTo(reportingStatusPath)).willReturn(upstream))
        val result = route(app, FakeRequest(POST, callbackPath).withHeaders(AUTHORIZATION -> callbackAuth)).get
        status(result) mustBe BAD_GATEWAY
        contentAsJson(result) mustBe Json.obj(
          errorCodeField    -> reportingStatusUnavailableCode,
          errorMessageField -> reportingStatusUnavailableMessage
        )
        storedPeriods mustBe Seq.empty
      }
    }

    "return a server error when the callback cannot be stored" in {
      val collection = reconciliationReportCallbackRepository.collection
      val indexName  = "testRejectSecondPeriod"
      await(collection.createIndex(Indexes.ascending("zReference"), IndexOptions().name(indexName).unique(true)).toFuture())
      try {
        await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 8, Instant.parse("2050-05-19T23:59:59Z")))
        stubFor(get(urlEqualTo(reportingStatusPath)).willReturn(aResponse().withStatus(OK).withHeader(CONTENT_TYPE, JSON).withBody(callbackBody)))

        val result = route(app, FakeRequest(POST, callbackPath).withHeaders(AUTHORIZATION -> callbackAuth)).get
        status(result) mustBe INTERNAL_SERVER_ERROR
        contentAsJson(result) mustBe Json.obj(
          errorCodeField    -> internalServerErrorCode,
          errorMessageField -> internalServerErrorMessage
        )
        storedPeriods mustBe Seq(("Z9876", "2026-27", 8))
      } finally await(collection.dropIndex(indexName).toFuture())
    }
  }

  "POST test-only monthly callback route" should {
    "return 404 in the production application" in {
      status(
        route(app, FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/").withJsonBody(Json.obj("zReferences" -> Json.arr("Z9876")))).get
      ) mustBe NOT_FOUND
    }
  }

  "POST test-only monthly callback cleanup route" should {
    "return 404 in the production application" in {
      status(
        route(
          app,
          FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
            .withJsonBody(Json.obj("zReferences" -> Json.arr("Z9876")))
        ).get
      ) mustBe NOT_FOUND
      status(route(app, FakeRequest(DELETE, callbackPath)).get) mustBe NOT_FOUND
    }
  }
}
