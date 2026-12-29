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

package uk.gov.hmrc.disareporting

import play.api.{Configuration, Environment}
import play.api.inject.{Binding, Module => AppModule}
import uk.gov.hmrc.disareporting.config.{InternalAuthTokenInitialiser, InternalAuthTokenInitialiserImpl}
import uk.gov.hmrc.disareporting.testOnly.TestOnlySubmissionTimeSource
import uk.gov.hmrc.disareporting.utils.{SystemClock, TimeSource}
import uk.gov.hmrc.disareporting.validators.{RegexZReferenceValidator, ZReferenceValidator}

import java.time.Clock

class Module extends AppModule {

  override def bindings(
    environment:   Environment,
    configuration: Configuration
  ): Seq[Binding[_]] =
    val router = configuration.getOptional[String]("application.router").orElse(configuration.getOptional[String]("play.http.router"))
    val timeSource =
      if (router.contains("testOnlyDoNotUseInAppConf.Routes")) bind[TimeSource].to[TestOnlySubmissionTimeSource]
      else bind[TimeSource].to[SystemClock]

    timeSource ::
      bind[AppInitialiser].toSelf.eagerly() ::
      bind[InternalAuthTokenInitialiser].to[InternalAuthTokenInitialiserImpl] ::
      bind[Clock].toInstance(Clock.systemDefaultZone) ::
      bind[ZReferenceValidator].to[RegexZReferenceValidator] ::
      Nil
}
