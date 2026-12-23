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

package uk.gov.hmrc.disareporting.connectors.monthly

import com.typesafe.config.ConfigFactory
import org.mockito.ArgumentMatchers.{any, eq as eqTo}
import org.mockito.Mockito.*
import play.api.http.HeaderNames.{AUTHORIZATION, CONTENT_TYPE}
import play.api.http.MimeTypes.JSON
import play.api.http.Status.*
import uk.gov.hmrc.disareporting.config.AppConfig
import uk.gov.hmrc.disareporting.utils.{ActorSystemSpecSupport, BaseSpec}
import uk.gov.hmrc.http.client.{HttpClientV2, RequestBuilder}
import uk.gov.hmrc.http.*

import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.DurationInt

class MonthlyReconciliationReportHipConnectorSpec extends BaseSpec with ActorSystemSpecSupport {
  private implicit val ec: ExecutionContext = ExecutionContext.global
  private val baseUrl     = "http://localhost:8470"
  private val reportUrl   = url"$baseUrl/monthly/Z9876/2026-27/SEP/results"

  private def setup(): (MonthlyReconciliationReportHipConnector, HttpClientV2, RequestBuilder) = {
    val client  = mock[HttpClientV2]
    val builder = mock[RequestBuilder]
    val config  = mock[AppConfig]
    when(config.hipBaseUrl).thenReturn(baseUrl)
    when(config.monthlyReconciliationReportBearerToken).thenReturn("test-bearer")
    when(client.get(eqTo(reportUrl))(any[HeaderCarrier])).thenReturn(builder)
    when(builder.setHeader(AUTHORIZATION -> "Bearer test-bearer")).thenReturn(builder)
    when(builder.transform(any())).thenReturn(builder)
    val retries = ConfigFactory.parseString("http-verbs.retries.intervals = [1 millisecond, 1 millisecond]")
    (new MonthlyReconciliationReportHipConnector(actorSystem, retries, client, config), client, builder)
  }

  private def get(connector: MonthlyReconciliationReportHipConnector): Future[HttpResponse] =
    connector.getMonthlyReport("Z9876", "2026-27", "SEP", None, 200)(HeaderCarrier())

  "MonthlyReconciliationReportHipConnector.getMonthlyReport" should {
    "retry a transient server response then return success" in {
      val (connector, _, builder) = setup()
      when(builder.execute[HttpResponse](any(), any()))
        .thenReturn(Future.successful(HttpResponse(SERVICE_UNAVAILABLE)), Future.successful(HttpResponse(OK, "report")))

      Await.result(get(connector), 5.seconds).status mustBe OK
      verify(builder, times(2)).execute[HttpResponse](any(), any())
    }

    "not retry a client error" in {
      val (connector, _, builder) = setup()
      val response                = HttpResponse(BAD_REQUEST, "invalid")
      when(builder.execute[HttpResponse](any(), any())).thenReturn(Future.successful(response))

      Await.result(get(connector), 5.seconds) mustBe response
      verify(builder, times(1)).execute[HttpResponse](any(), any())
    }

    "return the final raw server response after exhausting retries" in {
      val (connector, _, builder) = setup()
      val response                = HttpResponse(SERVICE_UNAVAILABLE, "HIP unavailable", Map(CONTENT_TYPE -> Seq(JSON)))
      when(builder.execute[HttpResponse](any(), any())).thenReturn(Future.successful(response))

      Await.result(get(connector), 5.seconds) mustBe response
      verify(builder, times(3)).execute[HttpResponse](any(), any())
    }
  }
}
