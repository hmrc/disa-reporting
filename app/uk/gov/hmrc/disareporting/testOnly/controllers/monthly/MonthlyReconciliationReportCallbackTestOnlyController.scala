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

import play.api.Logging
import play.api.libs.json.{Json, Reads}
import play.api.mvc.*
import uk.gov.hmrc.disareporting.services.monthly.MonthlyReconciliationReportService
import uk.gov.hmrc.disareporting.utils.ResultsUtil
import uk.gov.hmrc.disareporting.validators.ZReferenceValidator
import uk.gov.hmrc.play.bootstrap.backend.controller.BackendController

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

@Singleton
class MonthlyReconciliationReportCallbackTestOnlyController @Inject() (
  cc:                  ControllerComponents,
  service:             MonthlyReconciliationReportService,
  zReferenceValidator: ZReferenceValidator
)(implicit ec:         ExecutionContext)
    extends BackendController(cc)
    with Logging {

  def cleanup: Action[CleanupRequest] = Action.async(parse.json[CleanupRequest]) { request =>
    val normalised = request.body.zReferences.map(zReferenceValidator.normalise)
    if (request.body.zReferences.isEmpty || normalised.exists(_.isEmpty)) {
      Future.successful(ResultsUtil.invalidZReference)
    } else {
      service.deleteCallbacks(normalised.flatten.distinct).map(_ => NoContent).recover { case NonFatal(error) =>
        logger.warn(
          "[MonthlyReconciliationReportCallbackTestOnlyController][cleanup] Could not delete reconciliation callbacks",
          error
        )
        ResultsUtil.internalServerError
      }
    }
  }
}

final case class CleanupRequest(zReferences: List[String])

object CleanupRequest {
  implicit val reads: Reads[CleanupRequest] = Json.reads[CleanupRequest]
}
