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

package uk.gov.hmrc.disareporting.controllers.actions

import play.api.http.HeaderNames.AUTHORIZATION
import play.api.http.HeaderNames.WWW_AUTHENTICATE
import play.api.libs.json.Json
import play.api.mvc.*
import uk.gov.hmrc.disareporting.utils.Constants.*

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

@Singleton
class BasicAuthenticationAuthAction @Inject() (bodyParser: BodyParsers.Default)(implicit ec: ExecutionContext) {

  def withCredentials(configuredUsername: String, configuredPassword: String): ActionBuilder[Request, AnyContent] =
    new CredentialsAction(configuredUsername, configuredPassword)

  private final class CredentialsAction(configuredUsername: String, configuredPassword: String) extends ActionBuilder[Request, AnyContent] {
    override def parser:                     BodyParser[AnyContent] = bodyParser
    override protected def executionContext: ExecutionContext       = ec

    override def invokeBlock[A](request: Request[A], block: Request[A] => Future[Result]): Future[Result] =
      request.headers.get(AUTHORIZATION).flatMap(parseHeader) match
        case None => Future.successful(unauthorized)
        case Some((username, password)) =>
          val usernameMatches = credentialMatches(username, configuredUsername)
          val passwordMatches = credentialMatches(password, configuredPassword)
          if (usernameMatches & passwordMatches & configuredUsername.nonEmpty & configuredPassword.nonEmpty) {
            block(request)
          } else {
            Future.successful(
              Results.Forbidden(
                Json.obj(
                  errorCodeField    -> forbiddenCode,
                  errorMessageField -> forbiddenMessage
                )
              )
            )
          }
  }

  private def unauthorized: Result =
    Results
      .Unauthorized(
        Json.obj(
          errorCodeField    -> unauthorizedCode,
          errorMessageField -> unauthorizedMessage
        )
      )
      // https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.2
      .withHeaders(WWW_AUTHENTICATE -> "Basic realm=\"disa-reporting\"")

  private def credentialMatches(actual: String, expected: String): Boolean =
    MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))

  private def parseHeader(header: String): Option[(String, String)] =
    header.split(" ", 2) match {
      case Array(scheme, encoded) if scheme.equalsIgnoreCase("Basic") =>
        decodeBasicCredentials(encoded).flatMap { text =>
          text.split(":", 2) match {
            case Array(username, password) if hasNoControlCharacters(text) =>
              Some(username -> password)
            case _ => None
          }
        }
      case _ => None
    }

  private def decodeBasicCredentials(encoded: String): Option[String] =
    Try {
      val bytes = Base64.getDecoder.decode(encoded.trim)
      StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString
    }.toOption

  private def hasNoControlCharacters(text: String): Boolean =
    !text.exists(character => Character.isISOControl(character))
}
