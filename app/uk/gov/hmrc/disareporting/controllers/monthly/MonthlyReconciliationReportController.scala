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

package uk.gov.hmrc.disareporting.controllers.monthly

import play.api.Logging
import play.api.http.HeaderNames.CONTENT_TYPE
import play.api.libs.json.Json
import play.api.mvc.*
import uk.gov.hmrc.disareporting.config.AppConfig
import uk.gov.hmrc.disareporting.controllers.actions.BasicAuthenticationAuthAction
import uk.gov.hmrc.disareporting.models.monthly.{MonthlyReconciliationReportCallbackResponse, MonthlyReconciliationReportCallbackResponseStatus}
import uk.gov.hmrc.disareporting.services.monthly.{MonthlyReconciliationReportService, ReportingStatusUnavailable}
import uk.gov.hmrc.disareporting.utils.LoggingUtil
import uk.gov.hmrc.disareporting.utils.ResultsUtil.*
import uk.gov.hmrc.disareporting.validators.ZReferenceValidator
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.play.bootstrap.backend.controller.BackendController
import uk.gov.hmrc.play.http.HeaderCarrierConverter

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

@Singleton
class MonthlyReconciliationReportController @Inject() (
  cc:                            ControllerComponents,
  service:                       MonthlyReconciliationReportService,
  zReferenceValidator:           ZReferenceValidator,
  basicAuthenticationAuthAction: BasicAuthenticationAuthAction,
  appConfig:                     AppConfig
)(implicit ec:                   ExecutionContext)
    extends BackendController(cc)
    with Logging {

  private lazy val callbackAuthentication =
    basicAuthenticationAuthAction.withCredentials(appConfig.reportingCallbackUsername, appConfig.reportingCallbackPassword)

  def getMonthlyReport(zReference: String, taxYear: String, month: String, cursor: Option[String], limit: Int): Action[AnyContent] =
    Action.async { request =>
      implicit val hc: HeaderCarrier = HeaderCarrierConverter.fromRequest(request)
      service
        .getMonthlyReport(zReference, taxYear, month, cursor, limit)
        .map { response =>
          val result = Status(response.status)(response.body)
          response.header(CONTENT_TYPE).fold(result)(result.as)
        }
        .recover { case NonFatal(error) =>
          logger.warn("[MonthlyReconciliationReportController][getMonthlyReport] Could not retrieve the reconciliation report from HIP", error)
          BadGateway
        }
    }

  def monthlyReportCallback(zReference: String): Action[Unit] =
    callbackAuthentication.async(parse.empty) { request =>
      implicit val hc: HeaderCarrier = HeaderCarrierConverter.fromRequest(request)
      zReferenceValidator.normalise(zReference) match {
        case None => Future.successful(invalidZReference)
        case Some(normalisedZReference) =>
          service.handleMonthlyReportCallback(normalisedZReference).map(_ => NoContent).recover {
            case error: ReportingStatusUnavailable =>
              logger.warn(
                s"[MonthlyReconciliationReportController][monthlyReportCallback] Could not resolve the reporting period for a reconciliation callback: ${LoggingUtil
                  .upstreamFailureDetail(Option(error.getCause))}"
              )
              reportingStatusUnavailable
            case NonFatal(error) =>
              logger.error("[MonthlyReconciliationReportController][monthlyReportCallback] Could not store a reconciliation callback", error)
              internalServerError
          }
      }
    }

  def getLatestMonthlyReportCallback(zReference: String): Action[AnyContent] =
    Action.async { _ =>
      zReferenceValidator.normalise(zReference) match {
        case None => Future.successful(invalidZReference)
        case Some(normalisedZReference) =>
          service
            .getLatestMonthlyReportCallback(normalisedZReference)
            .map {
              case None => callbackNotFound
              case Some(callback) =>
                val response = MonthlyReconciliationReportCallbackResponse(
                  zReference = callback.zReference,
                  taxYear = callback.taxYear,
                  month = callback.month,
                  status = MonthlyReconciliationReportCallbackResponseStatus(callback.status.state, callback.status.date),
                  expiresAt = callback.expiresAt
                )
                Ok(Json.toJson(response))
            }
            .recover { case NonFatal(error) =>
              logger.error(
                "[MonthlyReconciliationReportController][getLatestMonthlyReportCallback] Could not retrieve a reconciliation callback",
                error
              )
              internalServerError
            }
      }
    }
}
