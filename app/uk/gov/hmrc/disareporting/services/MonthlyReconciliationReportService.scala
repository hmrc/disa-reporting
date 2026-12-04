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

package uk.gov.hmrc.disareporting.services

import uk.gov.hmrc.disareporting.connectors.MonthlyReconciliationReportHipConnector
import uk.gov.hmrc.http.{HeaderCarrier, HttpResponse}

import javax.inject.{Inject, Singleton}
import scala.concurrent.Future

@Singleton
class MonthlyReconciliationReportService @Inject() (connector: MonthlyReconciliationReportHipConnector):

  def getMonthlyReport(
    zReference:  String,
    taxYear:     String,
    month:       String,
    cursor:      Option[String],
    limit:       Int
  )(implicit hc: HeaderCarrier): Future[HttpResponse] =
    connector.getMonthlyReport(zReference, taxYear, month, cursor, limit)
