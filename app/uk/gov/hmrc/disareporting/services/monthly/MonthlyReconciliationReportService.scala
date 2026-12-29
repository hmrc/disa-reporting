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

package uk.gov.hmrc.disareporting.services.monthly

import play.api.Logging
import uk.gov.hmrc.disareporting.connectors.monthly.{MonthlyReconciliationReportHipConnector, MonthlyReturnSubmissionConnector}
import uk.gov.hmrc.disareporting.models.monthly.MonthlyReconciliationReportCallback
import uk.gov.hmrc.disareporting.repositories.monthly.MonthlyReconciliationReportCallbackRepository
import uk.gov.hmrc.disareporting.utils.TimeSource
import uk.gov.hmrc.http.{HeaderCarrier, HttpResponse}

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

final class ReportingStatusUnavailable(cause: Throwable) extends RuntimeException("Reporting status unavailable", cause)

@Singleton
class MonthlyReconciliationReportService @Inject() (
  connector:           MonthlyReconciliationReportHipConnector,
  repository:          MonthlyReconciliationReportCallbackRepository,
  timeSource:          TimeSource,
  submissionConnector: MonthlyReturnSubmissionConnector
)(implicit ec:         ExecutionContext)
    extends Logging {

  def getMonthlyReport(
    zReference:  String,
    taxYear:     String,
    month:       String,
    cursor:      Option[String],
    limit:       Int
  )(implicit hc: HeaderCarrier): Future[HttpResponse] =
    connector.getMonthlyReport(zReference, taxYear, month, cursor, limit)

  def getLatestMonthlyReportCallback(zReference: String): Future[Option[MonthlyReconciliationReportCallback]] =
    timeSource.instant(zReference).flatMap(repository.findLatestCallback(zReference, _))

  def handleMonthlyReportCallback(zReference: String)(implicit hc: HeaderCarrier): Future[Unit] =
    submissionConnector
      .getReportingPeriod(zReference)
      .recoverWith { case NonFatal(error) => Future.failed(new ReportingStatusUnavailable(error)) }
      .flatMap { period =>
        repository
          .upsertCallbackReceived(
            zReference,
            period.taxYear,
            period.month,
            period.nextReportingWindowEnd,
            timeSource.simulatedReceipt(period.resolvedAt)
          )
          .map { _ =>
            logger.info(
              s"[MonthlyReconciliationReportService][handleMonthlyReportCallback] Accepted reconciliation callback for $zReference, ${period.taxYear} month ${period.month}"
            )
          }
      }

  def deleteCallbacks(zReferences: List[String]): Future[Unit] = repository.deleteByZReferences(zReferences)
}
