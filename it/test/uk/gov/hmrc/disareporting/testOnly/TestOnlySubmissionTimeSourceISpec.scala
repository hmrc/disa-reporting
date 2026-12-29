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

package uk.gov.hmrc.disareporting.testOnly

import com.github.tomakehurst.wiremock.client.WireMock.{status as _, *}
import org.mongodb.scala.ObservableFuture
import org.mongodb.scala.bson.Document
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.disareporting.BaseISpec
import uk.gov.hmrc.http.test.WireMockSupport

import java.time.Instant

class TestOnlySubmissionTimeSourceISpec extends BaseISpec with WireMockSupport {
  override protected def configOverrides: Map[String, Any] = Map(
    "application.router"                                 -> "testOnlyDoNotUseInAppConf.Routes",
    "microservice.services.disa-returns-submission.host" -> wireMockHost,
    "microservice.services.disa-returns-submission.port" -> wireMockPort
  )

  private val callback  = "/monthly/Z9876/callbacks/reconciliation/"
  private val overrides = "/disa-returns-submission/test-only/overrides/Z9876"

  private def setClock(value: String): Unit =
    stubFor(get(urlEqualTo(overrides)).willReturn(okJson(s"""{"zReference":"Z9876","clock":$value}""")))

  private def latest = route(app, FakeRequest(GET, callback + "latest")).get

  "The test router" should {
    "keep historical callbacks until their simulated deadline and reflect clock changes without another callback" in {
      stubFor(
        get(urlEqualTo("/disa-returns-submission/monthly/Z9876/reporting-status")).willReturn(
          okJson(
            """{"taxYear":"2020-21","month":9,"reportingWindowStart":"2020-10-06T00:00:00Z",
          |"reportingWindowEnd":"2020-10-19T23:59:59Z","resolvedAt":"2020-10-20T00:00:00Z"}""".stripMargin
          )
        )
      )
      val request = FakeRequest(POST, callback).withHeaders(AUTHORIZATION -> ("Basic " + encodeBase64("local-hip-user:local-hip-password")))
      status(route(app, request).get) mustBe NO_CONTENT
      val stored = await(reconciliationReportCallbackRepository.collection.find().toFuture()).head
      stored.expiresAt.isAfter(Instant.now()) mustBe true
      val document = await(reconciliationReportCallbackRepository.collection.withDocumentClass[Document]().find().toFuture()).head
      document.get("simulatedExpiresAt").get.asDateTime().getValue mustBe Instant.parse("2020-11-19T23:59:59Z").toEpochMilli

      setClock("""{"date":"2020-11-08"}""")
      val result = latest
      status(result) mustBe OK
      val body = contentAsJson(result)
      (body \ "month").as[Int] mustBe 9
      (body \ "status" \ "date").as[String] mustBe "2020-10-20T00:00:00Z"
      (body \ "expiresAt").as[String] mustBe "2020-11-19T23:59:59Z"

      setClock("""{"date":"2020-11-20"}""")
      status(latest) mustBe NOT_FOUND
      setClock("null")
      status(latest) mustBe NOT_FOUND
    }

    "use wall time without an override and expire future records when the client's clock reaches the deadline" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2049-50", 9, Instant.parse("2050-01-01T00:00:00Z")))
      setClock("null")
      status(latest) mustBe OK
      setClock("""{"date":"2050-01-01"}""")
      status(latest) mustBe NOT_FOUND
    }

    "surface a failed clock lookup instead of silently using the system clock" in {
      stubFor(get(urlEqualTo(overrides)).willReturn(serverError()))
      status(latest) mustBe INTERNAL_SERVER_ERROR
    }
  }
}
