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

import play.api.http.HeaderNames.AUTHORIZATION
import play.api.http.Status.INTERNAL_SERVER_ERROR
import com.typesafe.config.Config
import org.apache.pekko.actor.ActorSystem
import uk.gov.hmrc.disareporting.config.AppConfig
import uk.gov.hmrc.disareporting.connectors.RetryableResponse
import uk.gov.hmrc.disareporting.utils.Constants.*
import uk.gov.hmrc.http.HttpReads.Implicits.readRaw
import uk.gov.hmrc.http.client.HttpClientV2
import uk.gov.hmrc.http.*

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}

@Singleton
class MonthlyReconciliationReportHipConnector @Inject() (
  val actorSystem:   ActorSystem,
  val configuration: Config,
  httpClient:        HttpClientV2,
  appConfig:         AppConfig
)(implicit ec:       ExecutionContext)
    extends Retries {

  def getMonthlyReport(
    zReference:  String,
    taxYear:     String,
    month:       String,
    cursor:      Option[String],
    limit:       Int
  )(implicit hc: HeaderCarrier): Future[HttpResponse] = {
    val queryParams = Seq(limitQueryParam -> limit.toString) ++ cursor.map(cursorQueryParam -> _)
    retryFor("GET Monthly reconciliation report") {
      case _: RetryableResponse => true
      case _: BadGatewayException | _: GatewayTimeoutException => true
      case UpstreamErrorResponse.Upstream5xxResponse(_)        => true
    } {
      httpClient
        .get(url"${appConfig.hipBaseUrl}/monthly/$zReference/$taxYear/$month/results")
        .setHeader(AUTHORIZATION -> s"Bearer ${appConfig.monthlyReconciliationReportBearerToken}")
        .transform(_.withQueryStringParameters(queryParams*))
        .execute[HttpResponse]
        .flatMap { response =>
          if (response.status >= INTERNAL_SERVER_ERROR) {
            Future.failed(new RetryableResponse(response))
          } else {
            Future.successful(response)
          }
        }
    }.recover { case error: RetryableResponse => error.response }
  }
}
