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

package uk.gov.hmrc.disareporting.utils

import com.fasterxml.jackson.core.JsonProcessingException
import play.api.libs.json.JsResultException
import uk.gov.hmrc.http.UpstreamErrorResponse

object LoggingUtil {
  def upstreamFailureDetail(error: Option[Throwable]): String =
    error match {
      case Some(upstream: UpstreamErrorResponse) => s"upstream HTTP status ${upstream.statusCode}"
      case Some(_: JsResultException)            => "invalid Submission response (Play JSON)"
      case Some(_: JsonProcessingException)      => "invalid Submission response (Jackson JSON)"
      case Some(other)                           => s"Submission failure (${other.getClass.getSimpleName})"
      case None                                  => "Submission failure (unknown cause)"
    }
}
