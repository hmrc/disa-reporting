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

package uk.gov.hmrc.disareporting.testOnly.controllers.monthly

import com.github.tomakehurst.wiremock.client.WireMock.{status as _, *}
import uk.gov.hmrc.http.test.WireMockSupport
import org.mongodb.scala.ObservableFuture
import org.mongodb.scala.model.{IndexOptions, Indexes}
import play.api.http.HeaderNames.CONTENT_TYPE
import play.api.http.MimeTypes.JSON
import play.api.libs.json.Json
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.disareporting.BaseISpec
import uk.gov.hmrc.disareporting.utils.Constants.*

import java.time.Instant

class MonthlyReconciliationReportCallbackTestOnlyControllerISpec extends BaseISpec with WireMockSupport {

  override protected def configOverrides: Map[String, Any] =
    Map(
      "application.router"                                 -> "testOnlyDoNotUseInAppConf.Routes",
      "microservice.services.disa-returns-submission.host" -> wireMockHost,
      "microservice.services.disa-returns-submission.port" -> wireMockPort
    )

  private val bulkPath = "/test-only/monthly/callbacks/reconciliation/"
  private def receive(references: String*) =
    route(app, FakeRequest(POST, bulkPath).withJsonBody(Json.obj("zReferences" -> references.toList))).get

  private val callback        = "/monthly/z9876/callbacks/reconciliation/"
  private val reportingStatus = "/disa-returns-submission/monthly/Z9876/reporting-status"

  "POST /test-only/monthly/callbacks/reconciliation/" should {
    "accept one reference without HIP credentials, keep retries idempotent and leave the HIP route protected" in {
      stubPeriod("Z9876", 9)
      stubFor(
        get(urlEqualTo("/disa-returns-submission/test-only/overrides/Z9876")).willReturn(
          okJson(
            """{"zReference":"Z9876","clock":{"date":"2020-11-08"}}"""
          )
        )
      )
      status(route(app, FakeRequest(POST, callback)).get) mustBe UNAUTHORIZED
      status(receive("Z9876")) mustBe NO_CONTENT
      status(receive("Z9876")) mustBe NO_CONTENT
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).size mustBe 1
      val latest = route(app, FakeRequest(GET, callback + "latest")).get
      status(latest) mustBe OK
      val body = contentAsJson(latest)
      (body \ "zReference").as[String] mustBe "Z9876"
      (body \ "month").as[Int] mustBe 9
      (body \ "expiresAt").as[String] mustBe "2020-11-19T23:59:59Z"
    }

    "normalise and deduplicate references and resolve each client's own period" in {
      stubPeriod("Z1000", 8)
      stubPeriod("Z1001", 9)
      status(receive(" z1000 ", "Z1001", "Z1000")) mustBe NO_CONTENT
      verify(2, getRequestedFor(anyUrl()))
      val stored = await(reconciliationReportCallbackRepository.collection.find().toFuture())
      stored.map(r => r.zReference -> r.month).toMap mustBe Map("Z1000" -> 8, "Z1001" -> 9)
    }

    "reject invalid, empty and malformed batches before contacting Submission" in {
      status(receive("Z9876", "invalid")) mustBe BAD_REQUEST
      status(receive()) mustBe BAD_REQUEST
      status(route(app, FakeRequest(POST, bulkPath).withJsonBody(Json.obj("zReferences" -> "Z9876"))).get) mustBe BAD_REQUEST
      verify(0, getRequestedFor(anyUrl()))
    }

    "return only the failed references while retaining successful callbacks" in {
      stubFor(get(urlEqualTo(reportingStatus)).willReturn(serverError()))
      stubPeriod("Z4321", 9)
      val result = receive(" z9876 ", "Z4321", "Z9876")
      status(result) mustBe BAD_GATEWAY
      (contentAsJson(result) \ errorCodeField).as[String] mustBe reportingStatusUnavailableCode
      (contentAsJson(result) \ "failedZReferences").as[List[String]] mustBe List("Z9876")
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq("Z4321")
    }

    "report all failed references and return 500 when one of the writes fails" in {
      val collection = reconciliationReportCallbackRepository.collection
      val indexName  = "testRejectSecondPeriod"
      await(collection.createIndex(Indexes.ascending("zReference"), IndexOptions().name(indexName).unique(true)).toFuture())
      try {
        await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z4321", "2020-21", 8, Instant.parse("2050-05-19T23:59:59Z")))
        stubFor(get(urlEqualTo(reportingStatus)).willReturn(serverError()))
        stubPeriod("Z4321", 9)
        val result = receive("Z9876", "Z4321")
        status(result) mustBe INTERNAL_SERVER_ERROR
        (contentAsJson(result) \ errorCodeField).as[String] mustBe internalServerErrorCode
        (contentAsJson(result) \ "failedZReferences").as[List[String]] mustBe List("Z9876", "Z4321")
      } finally await(collection.dropIndex(indexName).toFuture())
    }
  }

  private def stubPeriod(reference: String, month: Int): Unit =
    stubFor(
      get(urlEqualTo(s"/disa-returns-submission/monthly/$reference/reporting-status")).willReturn(
        okJson(
          s"""{"taxYear":"2020-21","month":$month,"reportingWindowStart":"2020-10-06T00:00:00Z",
             |"reportingWindowEnd":"2020-10-19T23:59:59Z","resolvedAt":"2020-10-20T00:00:00Z"}""".stripMargin
        )
      )
    )

  "POST /test-only/monthly/callbacks/reconciliation/cleanup" should {
    "normalise and deduplicate references, delete all matching periods, preserve unrelated records, and be idempotent" in {
      val expiresAt = Instant.parse("2050-05-19T23:59:59Z")
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 10, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z4321", "2026-27", 9, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, expiresAt))

      val request = FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
        .withJsonBody(Json.obj("zReferences" -> Json.arr(" z9876 ", "Z9876", " z4321 ")))
      status(route(app, request).get) mustBe NO_CONTENT
      val remaining = await(reconciliationReportCallbackRepository.collection.find().toFuture())
      remaining.map(row => (row.zReference, row.taxYear, row.month)) mustBe
        Seq((testZReference, "2026-27", 9))
      status(route(app, request).get) mustBe NO_CONTENT
      await(reconciliationReportCallbackRepository.collection.find().toFuture()) mustBe remaining
    }

    "reject an invalid reference in an otherwise valid batch without deleting any records" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withJsonBody(Json.obj("zReferences" -> Json.arr(testZReference, "invalid")))
      ).get
      status(result) mustBe BAD_REQUEST
      contentAsJson(result) mustBe Json.obj(
        errorCodeField    -> invalidZReferenceCode,
        errorMessageField -> invalidZReferenceMessage
      )
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }

    "reject an empty list without deleting any records" in {
      await(
        reconciliationReportCallbackRepository.upsertCallbackReceived(
          testZReference,
          "2026-27",
          9,
          Instant.parse("2050-05-19T23:59:59Z")
        )
      )
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withJsonBody(Json.obj("zReferences" -> Json.arr()))
      ).get
      status(result) mustBe BAD_REQUEST
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }

    "reject malformed JSON without deleting any records" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withHeaders(CONTENT_TYPE -> JSON)
          .withBody("{")
      ).get
      status(result) mustBe BAD_REQUEST
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }
  }
}
