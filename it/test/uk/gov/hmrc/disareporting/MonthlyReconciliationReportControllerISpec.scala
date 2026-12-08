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

package uk.gov.hmrc.disareporting

import com.github.tomakehurst.wiremock.client.WireMock.{status as _, *}
import com.github.tomakehurst.wiremock.http.Fault
import org.scalatestplus.play.PlaySpec
import org.scalatestplus.play.guice.GuiceOneAppPerSuite
import play.api.Application
import play.api.http.HeaderNames.{AUTHORIZATION, CONTENT_TYPE}
import play.api.http.MimeTypes.JSON
import play.api.inject.guice.GuiceApplicationBuilder
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.http.test.WireMockSupport

class MonthlyReconciliationReportControllerISpec extends PlaySpec with GuiceOneAppPerSuite with WireMockSupport {
  override def fakeApplication(): Application =
    GuiceApplicationBuilder()
      .configure(
        "microservice.services.hip.host" -> wireMockHost,
        "microservice.services.hip.port" -> wireMockPort
      )
      .build()

  private val reportPath = "/monthly/Z1234/2026-27/SEP/results"
  private val hipBearerToken = "Bearer test-bearer"
  private val callerBearerToken = "Bearer test-token"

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

    "return 502 if the connection to HIP fails" in {
      stubFor(get(urlPathEqualTo(reportPath)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)))

      val result = route(app, FakeRequest(GET, reportPath)).get

      status(result) mustBe BAD_GATEWAY
    }
  }
}
