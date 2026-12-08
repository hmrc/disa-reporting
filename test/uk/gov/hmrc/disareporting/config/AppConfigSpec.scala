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

import org.scalatest.matchers.must.Matchers.mustBe
import play.api.Configuration
import uk.gov.hmrc.disareporting.utils.BaseSpec
import uk.gov.hmrc.play.bootstrap.config.ServicesConfig

class AppConfigSpec extends BaseSpec {
  private val configuredToken = "configured-test-token"
  private val configMap: Map[String, Any] = Map(
    "appName"                                                          -> "disa-reporting",
    "microservice.services.hip.host"                                   -> "localhost",
    "microservice.services.hip.port"                                   -> 12109,
    "microservice.services.hip.monthlyReconciliationReportBearerToken" -> configuredToken
  )

  private val configuration = Configuration.from(configMap)
  private val appConfig     = new AppConfig(new ServicesConfig(configuration))

  "AppConfig" should {

    "read the right name" in {
      appConfig.appName mustBe "disa-reporting"
    }

    "read the HIP base URL" in {
      appConfig.hipBaseUrl mustBe "http://localhost:12109"
    }

    "read the monthly reconciliation report bearer token" in {
      appConfig.monthlyReconciliationReportBearerToken mustBe configuredToken
    }
  }
}
