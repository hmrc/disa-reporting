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

import org.mongodb.scala.ObservableFuture
import org.mongodb.scala.bson.Document
import org.scalatest.{BeforeAndAfterAll, BeforeAndAfterEach}
import org.scalatest.concurrent.IntegrationPatience
import org.scalatestplus.play.PlaySpec
import org.scalatestplus.play.guice.GuiceOneAppPerSuite
import play.api.Application
import play.api.inject.guice.{GuiceApplicationBuilder, GuiceableModule}
import play.api.test.Helpers.{await, defaultAwaitTimeout}
import uk.gov.hmrc.disareporting.repositories.monthly.MonthlyReconciliationReportCallbackRepository
import uk.gov.hmrc.disareporting.utils.Constants.*
import uk.gov.hmrc.disareporting.utils.InjectorSupport
import uk.gov.hmrc.disareporting.utils.TestData
import uk.gov.hmrc.mongo.test.MongoSupport

import java.nio.charset.StandardCharsets.UTF_8
import java.util.{Arrays, Base64, UUID}

trait BaseISpec
    extends PlaySpec
    with BeforeAndAfterAll
    with BeforeAndAfterEach
    with GuiceOneAppPerSuite
    with MongoSupport
    with IntegrationPatience
    with InjectorSupport
    with TestData {
  override protected val databaseName: String = s"disa-reporting-it-${UUID.randomUUID()}"

  protected lazy val reconciliationReportCallbackRepository: MonthlyReconciliationReportCallbackRepository =
    inject[MonthlyReconciliationReportCallbackRepository]

  protected def configOverrides: Map[String, Any] = Map.empty

  protected def bindingOverrides: Seq[GuiceableModule] = Seq.empty

  protected def encodeBase64(value: String): String =
    Base64.getEncoder.encodeToString(value.getBytes(UTF_8))

  override def fakeApplication(): Application =
    val baseConfig = Map(
      "mongodb.uri"                     -> mongoUri,
      "http-verbs.retries.intervals"    -> Arrays.asList("1ms", "1ms"),
      createInternalAuthTokenOnStartKey -> false
    )

    GuiceApplicationBuilder()
      .configure(baseConfig ++ configOverrides)
      .overrides(bindingOverrides*)
      .build()

  override protected def beforeEach(): Unit = {
    super.beforeEach()
    await(reconciliationReportCallbackRepository.initialised)
    await(reconciliationReportCallbackRepository.collection.deleteMany(Document()).toFuture())
  }

  override protected def afterAll(): Unit =
    try dropDatabase()
    finally {
      mongoClient.close()
      super.afterAll()
    }
}
