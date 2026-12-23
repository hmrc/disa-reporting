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

import com.typesafe.config.ConfigFactory
import org.apache.pekko.Done
import org.mockito.ArgumentMatchers.{any, eq as eqTo}
import org.mockito.Mockito.*
import play.api.http.HeaderNames
import play.api.http.Status.*
import play.api.libs.concurrent.Futures
import play.api.libs.json.{JsObject, Json}
import play.api.test.Helpers.{await, defaultAwaitTimeout}
import uk.gov.hmrc.http.client.{HttpClientV2, RequestBuilder}
import uk.gov.hmrc.http.*
import uk.gov.hmrc.disareporting.utils.{ActorSystemSpecSupport, BaseSpec}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration

class InternalAuthTokenInitialiserSpec extends BaseSpec with ActorSystemSpecSupport {

  private implicit val ec: ExecutionContext = ExecutionContext.global
  private val serviceUrl  = "http://localhost:8470"
  private val token       = "local-disa-reporting-internal-auth-token"

  private class TestFutures extends Futures {
    override def timeout[A](duration: FiniteDuration)(future: => Future[A]): Future[A]    = future
    override def delayed[A](duration: FiniteDuration)(future: => Future[A]): Future[A]    = future
    override def delay(duration: FiniteDuration):                            Future[Done] = Future.successful(Done)
  }

  private def config(enabled: Boolean) = {
    val appConfig = mock[AppConfig]
    when(appConfig.createInternalAuthTokenOnStart).thenReturn(enabled)
    when(appConfig.internalAuthBaseUrl).thenReturn(serviceUrl)
    when(appConfig.internalAuthToken).thenReturn(token)
    appConfig
  }

  private def initialiser(appConfig: AppConfig, http: HttpClientV2) =
    new InternalAuthTokenInitialiserImpl(
      actorSystem,
      appConfig,
      ConfigFactory.parseString("http-verbs.retries.intervals = [1 millisecond, 1 millisecond]"),
      http,
      new TestFutures
    )

  private def getBuilder(http: HttpClientV2): RequestBuilder = {
    val builder = mock[RequestBuilder]
    when(http.get(eqTo(url"$serviceUrl/test-only/token"))(any[HeaderCarrier])).thenReturn(builder)
    when(builder.setHeader(HeaderNames.AUTHORIZATION -> token)).thenReturn(builder)
    builder
  }

  "InternalAuthTokenInitialiser" should {
    "not call Internal Auth when startup provisioning is disabled" in {
      val http = mock[HttpClientV2]
      await(initialiser(config(enabled = false), http).initialised) mustBe Done
      verify(http, never()).get(any())(any[HeaderCarrier])
      verify(http, never()).post(any())(any[HeaderCarrier])
    }

    "use an existing token and skip creation" in {
      val http = mock[HttpClientV2]
      val get  = getBuilder(http)
      when(get.execute[HttpResponse](any(), any())).thenReturn(Future.successful(HttpResponse(OK)))

      await(initialiser(config(enabled = true), http).initialised) mustBe Done

      verify(get).execute[HttpResponse](any(), any())
      verify(http, never()).post(any())(any[HeaderCarrier])
    }

    "create a missing token with only Submission READ permission" in {
      val http = mock[HttpClientV2]
      val get  = getBuilder(http)
      when(get.execute[HttpResponse](any(), any())).thenReturn(Future.successful(HttpResponse(NOT_FOUND)))
      val post = mock[RequestBuilder]
      when(http.post(eqTo(url"$serviceUrl/test-only/token"))(any[HeaderCarrier])).thenReturn(post)
      when(post.withBody(any[JsObject]())(any(), any(), any())).thenReturn(post)
      when(post.execute[Either[UpstreamErrorResponse, HttpResponse]](any(), any()))
        .thenReturn(Future.successful(Right(HttpResponse(CREATED))))

      await(initialiser(config(enabled = true), http).initialised) mustBe Done

      verify(post).withBody(
        eqTo(
          Json.obj(
            "token"     -> token,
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
      )(any(), any(), any())
    }

    "not register a token for an unexpected client error" in {
      val http = mock[HttpClientV2]
      val get  = getBuilder(http)
      when(get.execute[HttpResponse](any(), any())).thenReturn(Future.successful(HttpResponse(UNAUTHORIZED)))

      await(initialiser(config(enabled = true), http).initialised.failed).getMessage mustBe
        "Unable to check internal-auth token"

      verify(http, never()).post(any())(any[HeaderCarrier])
    }
  }
}
