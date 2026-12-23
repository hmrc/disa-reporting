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

object Constants {
  val errorCodeField:    String = "code"
  val errorMessageField: String = "message"

  val callbackNotFoundCode:              String = "CALLBACK_NOT_FOUND"
  val callbackNotFoundMessage:           String = "Callback not found"
  val forbiddenCode:                     String = "FORBIDDEN"
  val forbiddenMessage:                  String = "Forbidden"
  val internalServerErrorCode:           String = "INTERNAL_SERVER_ERROR"
  val internalServerErrorMessage:        String = "Internal server error"
  val invalidZReferenceCode:             String = "INVALID_Z_REFERENCE"
  val invalidZReferenceMessage:          String = "Invalid Z-Reference"
  val reportingStatusUnavailableCode:    String = "REPORTING_STATUS_UNAVAILABLE"
  val reportingStatusUnavailableMessage: String = "Reporting status unavailable"
  val unauthorizedCode:                  String = "UNAUTHORIZED"
  val unauthorizedMessage:               String = "Unauthorized"

  val createInternalAuthTokenOnStartKey:     String = "create-internal-auth-token-on-start"
  val internalAuthTokenKey:                  String = "internal-auth.token"
  val reportingCallbackBasicAuthPasswordKey: String = "hip.reconciliation-callback.basic-auth.password"
  val reportingCallbackBasicAuthUsernameKey: String = "hip.reconciliation-callback.basic-auth.username"

  val cursorQueryParam: String = "cursor"
  val limitQueryParam:  String = "limit"

  val dateField:       String = "date"
  val expiresAtField:  String = "expiresAt"
  val monthField:      String = "month"
  val stateField:      String = "state"
  val statusField:     String = "status"
  val taxYearField:    String = "taxYear"
  val zReferenceField: String = "zReference"
}
