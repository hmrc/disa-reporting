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
import uk.gov.hmrc.disareporting.models.monthly.MonthlyReconciliationReportState.{CALLBACK_RECEIVED, callbackReceived}
import uk.gov.hmrc.disareporting.utils.BaseSpec

class MonthlyReconciliationReportStateSpec extends BaseSpec {
  "MonthlyReconciliationReportState" should {
    "round-trip all values using their canonical JSON strings" in {
      MonthlyReconciliationReportState.values.foreach { state =>
        Json.toJson(state) mustBe JsString(state.value)
        Json.fromJson[MonthlyReconciliationReportState](JsString(state.value)) mustBe JsSuccess(state)
      }

      Json.toJson(CALLBACK_RECEIVED) mustBe JsString(callbackReceived)
    }

    "reject lowercase and unknown JSON values" in {
      Json.fromJson[MonthlyReconciliationReportState](JsString("callbackReceived")).isError mustBe true
      Json.fromJson[MonthlyReconciliationReportState](JsString("UNKNOWN")).isError mustBe true
    }
  }
}
