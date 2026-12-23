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

package uk.gov.hmrc.disareporting.config

import javax.inject.{Inject, Singleton}
import play.api.Configuration
import uk.gov.hmrc.play.bootstrap.config.ServicesConfig
import uk.gov.hmrc.disareporting.utils.Constants.*

@Singleton
class AppConfig @Inject() (config: ServicesConfig, configuration: Configuration) {

  val appName:                String = config.getString("appName")
  lazy val hipBaseUrl:        String = config.baseUrl("hip")
  lazy val submissionBaseUrl: String = config.baseUrl("disa-returns-submission")
  lazy val reportingCallbackUsername: String =
    configuration.getOptional[String](reportingCallbackBasicAuthUsernameKey).getOrElse("")
  lazy val reportingCallbackPassword: String =
    configuration.getOptional[String](reportingCallbackBasicAuthPasswordKey).getOrElse("")
  lazy val internalAuthBaseUrl: String = config.baseUrl("internal-auth")
  lazy val internalAuthToken:   String = configuration.get[String](internalAuthTokenKey)
  lazy val createInternalAuthTokenOnStart: Boolean =
    configuration.getOptional[Boolean](createInternalAuthTokenOnStartKey).getOrElse(false)
  val monthlyReconciliationReportBearerToken: String =
    config.getConfString(
      "hip.monthlyReconciliationReportBearerToken",
      throw new IllegalStateException("Missing HIP monthly reconciliation report bearer token")
    )
}
