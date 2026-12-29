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

package uk.gov.hmrc.disareporting.repositories.monthly

import uk.gov.hmrc.disareporting.utils.Constants.*
import org.mongodb.scala.ObservableFuture
import org.mongodb.scala.bson.Document
import org.mongodb.scala.model.Filters
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.IntegrationPatience
import org.scalatest.matchers.must.Matchers.*
import org.scalatest.wordspec.AnyWordSpec
import play.api.test.Helpers.{await, defaultAwaitTimeout}
import uk.gov.hmrc.disareporting.models.monthly.*
import uk.gov.hmrc.disareporting.models.monthly.MonthlyReconciliationReportState.*
import uk.gov.hmrc.disareporting.utils.TestData
import uk.gov.hmrc.mongo.test.PlayMongoRepositorySupport

import java.time.*
import java.util.UUID
import scala.concurrent.{ExecutionContext, Future}

class MonthlyReconciliationReportCallbackRepositoryISpec
    extends AnyWordSpec
    with PlayMongoRepositorySupport[MonthlyReconciliationReportCallback]
    with IntegrationPatience
    with BeforeAndAfterAll
    with TestData {

  private implicit val ec: ExecutionContext = ExecutionContext.global
  private val callbackAt = Instant.parse("2050-04-05T06:07:08.123Z")
  private val clock      = Clock.fixed(callbackAt, ZoneOffset.UTC)

  override protected val databaseName: String = s"disa-reporting-expiry-${UUID.randomUUID()}"

  override protected val repository: MonthlyReconciliationReportCallbackRepository =
    new MonthlyReconciliationReportCallbackRepository(mongoComponent, clock)

  override protected def afterAll(): Unit =
    try dropDatabase()
    finally {
      mongoClient.close()
      super.afterAll()
    }

  "MonthlyReconciliationReportCallbackRepository" should {
    "persist the supplied expiry and a zero-second TTL index" in {
      await(repository.initialised)
      val expiresAt = Instant.parse("2050-05-19T23:59:59Z")
      await(repository.upsertCallbackReceived(testZReference, "2025-26", 4, expiresAt))

      val filter    = Filters.equal(zReferenceField, testZReference)
      val documents = await(repository.collection.withDocumentClass[Document]().find(filter).toFuture())
      documents must have size 1

      val status = documents.head.get(statusField).get.asDocument()
      status.get(stateField).asString().getValue mustBe callbackReceived
      status.get(dateField).asDateTime().getValue mustBe callbackAt.toEpochMilli
      documents.head.contains("lastCallbackAt") mustBe false
      documents.head.contains("simulatedExpiresAt") mustBe false

      val report = await(repository.collection.find(filter).toFuture()).head
      report.status.state mustBe CALLBACK_RECEIVED
      report.status.date mustBe callbackAt
      documents.head.get(expiresAtField).get.asDateTime().getValue mustBe expiresAt.toEpochMilli

      val ttlIndex = await(repository.collection.listIndexes().toFuture())
        .find(_.get("name").exists(_.asString().getValue == "monthlyReconciliationReportsTtl"))
      ttlIndex must not be empty
      ttlIndex.get.get("expireAfterSeconds").get.asNumber().intValue() mustBe 0
    }

    "preserve the first status and expiry on retries and keep concurrent deliveries to one record" in {
      val initialExpiry = Instant.parse("2050-05-19T23:59:59Z")
      val newerExpiry   = Instant.parse("2050-06-19T23:59:59Z")
      val newerCallbackAt = callbackAt.plusSeconds(10)
      val newerRepository = new MonthlyReconciliationReportCallbackRepository(mongoComponent, Clock.fixed(newerCallbackAt, ZoneOffset.UTC))

      await(Future.sequence(Seq(repository.upsertCallbackReceived("Z5678", "2025-26", 5, initialExpiry), newerRepository.upsertCallbackReceived("Z5678", "2025-26", 5, newerExpiry))))

      val concurrentRecords = await(repository.collection.find(Filters.equal(zReferenceField, "Z5678")).toFuture())
      concurrentRecords must have size 1
      concurrentRecords.head.status.state mustBe CALLBACK_RECEIVED
      concurrentRecords.head.expiresAt must (be(initialExpiry) or be(newerExpiry))

      val firstExpiry = concurrentRecords.head.expiresAt
      val retryExpiry =
        if (firstExpiry == initialExpiry) {
          newerExpiry
        }
        else {
          initialExpiry
        }
      await(newerRepository.upsertCallbackReceived("Z5678", "2025-26", 5, retryExpiry))

      val retriedRecords = await(repository.collection.find(Filters.equal(zReferenceField, "Z5678")).toFuture())
      retriedRecords must have size 1
      retriedRecords.head.status.date mustBe concurrentRecords.head.status.date
      retriedRecords.head.status.state mustBe concurrentRecords.head.status.state
      retriedRecords.head.expiresAt mustBe firstExpiry
    }

    "persist reports through the typed Mongo writer with canonical status BSON" in {
      val report = MonthlyReconciliationReportCallback(
        zReference = "Z4321",
        taxYear = "2025-26",
        month = 4,
        status = MonthlyReconciliationReportCallbackStatus(CALLBACK_RECEIVED, callbackAt),
        expiresAt = callbackAt.plusSeconds(37)
      )

      await(repository.collection.insertOne(report).toFuture())

      val typedReport = await(repository.collection.find(Filters.equal(zReferenceField, "Z4321")).toFuture()).head
      val rawDocument =
        await(repository.collection.withDocumentClass[Document]().find(Filters.equal(zReferenceField, "Z4321")).toFuture()).head
      val status = rawDocument.get(statusField).get.asDocument()

      typedReport mustBe report
      status.get(stateField).asString().getValue mustBe callbackReceived
      status.get(dateField).asDateTime().getValue mustBe callbackAt.toEpochMilli
    }
  }
}
