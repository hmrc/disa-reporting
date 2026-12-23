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

package uk.gov.hmrc.disareporting.config

import com.typesafe.config.Config
import org.apache.pekko.Done
import org.apache.pekko.actor.ActorSystem
import play.api.Logging
import play.api.http.HeaderNames
import play.api.http.Status.*
import play.api.libs.concurrent.Futures
import play.api.libs.json.Json
import play.api.libs.ws.JsonBodyWritables.writeableOf_JsValue
import uk.gov.hmrc.http.HttpReads.Implicits.{readEitherOf, readRaw}
import uk.gov.hmrc.http.client.HttpClientV2
import uk.gov.hmrc.http.*

import javax.inject.{Inject, Singleton}
import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future}

abstract class InternalAuthTokenInitialiser {
  final lazy val initialised: Future[Done] = initialise()
  protected def initialise(): Future[Done]
}

@Singleton
class InternalAuthTokenInitialiserImpl @Inject() (
  val actorSystem:   ActorSystem,
  appConfig:         AppConfig,
  val configuration: Config,
  httpClient:        HttpClientV2,
  futures:           Futures
)(implicit ec:       ExecutionContext)
    extends InternalAuthTokenInitialiser
    with Logging
    with Retries {

  override protected def initialise(): Future[Done] =
    if (!appConfig.createInternalAuthTokenOnStart) {
      Future.successful(Done)
    } else {
      futures.timeout(30.seconds)(ensureAuthToken())
    }

  private def ensureAuthToken(): Future[Done] =
    authTokenIsValid.flatMap {
      case true  => Future.successful(Done)
      case false => createClientAuthToken()
    }

  private def authTokenIsValid: Future[Boolean] =
    retryFor("GET Check auth token") {
      case _: BadGatewayException | _: GatewayTimeoutException => true
      case UpstreamErrorResponse.Upstream5xxResponse(_)        => true
    } {
      httpClient
        .get(url"${appConfig.internalAuthBaseUrl}/test-only/token")(HeaderCarrier())
        .setHeader(HeaderNames.AUTHORIZATION -> appConfig.internalAuthToken)
        .execute[HttpResponse]
        .flatMap { response =>
          response.status match {
            case OK        => Future.successful(true)
            case NOT_FOUND => Future.successful(false)
            case status if status >= INTERNAL_SERVER_ERROR =>
              Future.failed(UpstreamErrorResponse("Unable to check internal-auth token", status))
            case _ => Future.failed(new RuntimeException("Unable to check internal-auth token"))
          }
        }
        .recoverWith {
          case error: UpstreamErrorResponse if error.statusCode == NOT_FOUND =>
            Future.successful(false)
          case error: UpstreamErrorResponse =>
            Future.failed(UpstreamErrorResponse("Unable to check internal-auth token", error.statusCode))
        }
    }

  private def createClientAuthToken(): Future[Done] =
    retryFor("POST Initialise Auth token") {
      case _: BadGatewayException | _: GatewayTimeoutException => true
      case UpstreamErrorResponse.Upstream5xxResponse(_)        => true
    } {
      httpClient
        .post(url"${appConfig.internalAuthBaseUrl}/test-only/token")(HeaderCarrier())
        .withBody(
          Json.obj(
            "token"     -> appConfig.internalAuthToken,
            "principal" -> "disa-reporting",
            "permissions" -> Seq(
              Json.obj(
                "resourceType"     -> "disa-returns-submission",
                "resourceLocation" -> "*",
                "actions"          -> List("READ")
              )
            )
          )
        )
        .execute[Either[UpstreamErrorResponse, HttpResponse]]
        .flatMap {
          case Right(response) if response.status == CREATED => Future.successful(Done)
          case Left(error) =>
            Future.failed(UpstreamErrorResponse("Failed to initialise internal-auth token", error.statusCode))
          case Right(_) => Future.failed(new RuntimeException("Failed to initialise internal-auth token"))
        }
        .recoverWith { case error: UpstreamErrorResponse =>
          Future.failed(UpstreamErrorResponse("Failed to initialise internal-auth token", error.statusCode))
        }
    }
}
