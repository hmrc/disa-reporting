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
import uk.gov.hmrc.disareporting.services.monthly.{MonthlyReconciliationReportService, ReportingStatusUnavailable}
import uk.gov.hmrc.disareporting.utils.Constants.*
import uk.gov.hmrc.disareporting.utils.ResultsUtil.*
import uk.gov.hmrc.disareporting.validators.ZReferenceValidator
import uk.gov.hmrc.play.http.HeaderCarrierConverter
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

  def receive: Action[ZReferencesRequest] = withReferences { (references, request) =>
    val hc = HeaderCarrierConverter.fromRequest(request)
    references
      .foldLeft(Future.successful(Vector.empty[(String, String)])) { (previous, reference) =>
        previous.flatMap { failures =>
          service.handleMonthlyReportCallback(reference)(hc).map(_ => failures).recover {
            case _: ReportingStatusUnavailable => failures :+ (reference -> reportingStatusUnavailableCode)
            case NonFatal(error) =>
              logger.error("Could not store test reconciliation callback", error)
              failures :+ (reference -> internalServerErrorCode)
          }
        }
      }
      .map { failures =>
        if (failures.isEmpty) NoContent
        else {
          val failed = Json.obj("failedZReferences" -> failures.map(_._1))
          if (failures.exists(_._2 == internalServerErrorCode))
            InternalServerError(failed ++ Json.obj(errorCodeField -> internalServerErrorCode, errorMessageField -> internalServerErrorMessage))
          else
            BadGateway(failed ++ Json.obj(errorCodeField -> reportingStatusUnavailableCode, errorMessageField -> reportingStatusUnavailableMessage))
        }
      }
  }

  def cleanup: Action[ZReferencesRequest] = withReferences { (references, _) =>
    service.deleteCallbacks(references).map(_ => NoContent).recover { case NonFatal(error) =>
      logger.warn("[MonthlyReconciliationReportCallbackTestOnlyController][cleanup] Could not delete reconciliation callbacks", error)
      internalServerError
    }
  }

  private def withReferences(
    run: (List[String], Request[ZReferencesRequest]) => Future[Result]
  ): Action[ZReferencesRequest] = Action.async(parse.json[ZReferencesRequest]) { request =>
    val normalised = request.body.zReferences.map(zReferenceValidator.normalise)
    if (normalised.isEmpty || normalised.exists(_.isEmpty)) Future.successful(invalidZReference)
    else run(normalised.flatten.distinct, request)
  }
}

final case class ZReferencesRequest(zReferences: List[String])

object ZReferencesRequest {
  implicit val reads: Reads[ZReferencesRequest] = Json.reads[ZReferencesRequest]
}
