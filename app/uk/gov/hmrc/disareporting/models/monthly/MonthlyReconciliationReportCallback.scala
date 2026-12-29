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

package uk.gov.hmrc.disareporting.models.monthly

import play.api.libs.json.*
import uk.gov.hmrc.mongo.play.json.formats.MongoJavatimeFormats

import java.time.Instant
import java.time.format.DateTimeFormatter

enum MonthlyReconciliationReportState(val value: String) {
  case CALLBACK_RECEIVED extends MonthlyReconciliationReportState(MonthlyReconciliationReportState.callbackReceived)
}

object MonthlyReconciliationReportState {

  final val callbackReceived = "CALLBACK_RECEIVED"

  implicit val format: Format[MonthlyReconciliationReportState] = new Format[MonthlyReconciliationReportState] {
    override def reads(json: JsValue): JsResult[MonthlyReconciliationReportState] =
      json.validate[String].flatMap { value =>
        values
          .find(_.value == value)
          .map(JsSuccess(_))
          .getOrElse(JsError(s"Unknown reconciliation report state: $value"))
      }

    override def writes(state: MonthlyReconciliationReportState): JsValue = JsString(state.value)
  }
}

final case class MonthlyReconciliationReportCallbackStatus(state: MonthlyReconciliationReportState, date: Instant)

object MonthlyReconciliationReportCallbackStatus {
  implicit val instantFormat: Format[Instant]                                    = MongoJavatimeFormats.instantFormat
  implicit val format:        OFormat[MonthlyReconciliationReportCallbackStatus] = Json.format[MonthlyReconciliationReportCallbackStatus]
}

final case class MonthlyReconciliationReportCallback(
  zReference: String,
  taxYear:    String,
  month:      Int,
  status:     MonthlyReconciliationReportCallbackStatus,
  expiresAt:  Instant
)

object MonthlyReconciliationReportCallback {
  implicit val instantFormat: Format[Instant]                              = MongoJavatimeFormats.instantFormat
  implicit val format:        OFormat[MonthlyReconciliationReportCallback] = Json.format[MonthlyReconciliationReportCallback]
}

final case class MonthlyReconciliationReportCallbackResponseStatus(state: MonthlyReconciliationReportState, date: Instant)

object MonthlyReconciliationReportCallbackResponseStatus {
  implicit val instantWrites: Writes[Instant] = Writes(instant => JsString(DateTimeFormatter.ISO_INSTANT.format(instant)))
  implicit val writes: OWrites[MonthlyReconciliationReportCallbackResponseStatus] =
    Json.writes[MonthlyReconciliationReportCallbackResponseStatus]
}

final case class MonthlyReconciliationReportCallbackResponse(
  zReference: String,
  taxYear:    String,
  month:      Int,
  status:     MonthlyReconciliationReportCallbackResponseStatus,
  expiresAt:  Instant
)

object MonthlyReconciliationReportCallbackResponse {
  implicit val instantWrites: Writes[Instant]                                      = MonthlyReconciliationReportCallbackResponseStatus.instantWrites
  implicit val writes:        OWrites[MonthlyReconciliationReportCallbackResponse] = Json.writes[MonthlyReconciliationReportCallbackResponse]
}
