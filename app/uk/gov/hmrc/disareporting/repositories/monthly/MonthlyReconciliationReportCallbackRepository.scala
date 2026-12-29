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

import org.mongodb.scala.bson.*
import org.mongodb.scala.bson.conversions.Bson
import org.mongodb.scala.model.*
import uk.gov.hmrc.disareporting.models.monthly.*
import uk.gov.hmrc.disareporting.utils.Constants.*
import uk.gov.hmrc.mongo.MongoComponent
import uk.gov.hmrc.mongo.play.json.{Codecs, PlayMongoRepository}

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit.MILLIS
import java.util.concurrent.TimeUnit
import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}

@Singleton
class MonthlyReconciliationReportCallbackRepository @Inject() (
  mongoComponent: MongoComponent,
  clock:          Clock
)(implicit ec:    ExecutionContext)
    extends PlayMongoRepository[MonthlyReconciliationReportCallback](
      mongoComponent = mongoComponent,
      collectionName = "monthlyReconciliationReports",
      domainFormat = MonthlyReconciliationReportCallback.format,
      indexes = Seq(
        IndexModel(
          Indexes.ascending(expiresAtField),
          IndexOptions().name("monthlyReconciliationReportsTtl").expireAfter(0L, TimeUnit.SECONDS)
        ),
        IndexModel(
          Indexes.ascending(zReferenceField, taxYearField, monthField),
          IndexOptions().name("monthlyReconciliationReportPeriod").unique(true)
        )
      ),
      replaceIndexes = false
    ) {

  private val fiscalMonthRankField = "fiscalMonthRank"

  private val simulatedExpiryField = "simulatedExpiresAt"

  def findLatestCallback(zReference: String, now: Instant): Future[Option[MonthlyReconciliationReportCallback]] =
    initialised.flatMap { _ =>
      // Rotate calendar months so April sorts first and March sorts last within a tax year.
      val fiscalMonthRank = BsonDocument(
        "$mod" -> BsonArray(
          BsonDocument(
            "$add" -> BsonArray(
              BsonString("$" + monthField),
              BsonInt32(8)
            )
          ),
          BsonInt32(12)
        )
      )
      val pipeline: Seq[Bson] = Seq(
        Aggregates.`match`(Filters.equal(zReferenceField, zReference)),
        // Mongo TTL uses wall time. Restore the simulated deadline before filtering and returning test records.
        Aggregates.addFields(
          Field(expiresAtField, BsonDocument("$ifNull" -> BsonArray(BsonString("$" + simulatedExpiryField), BsonString("$" + expiresAtField))))
        ),
        Aggregates.`match`(Filters.gt(expiresAtField, BsonDateTime(now.toEpochMilli))),
        Aggregates.addFields(Field(fiscalMonthRankField, fiscalMonthRank)),
        Aggregates.sort(Sorts.descending(taxYearField, fiscalMonthRankField)),
        Aggregates.limit(1),
        Aggregates.project(Projections.exclude(fiscalMonthRankField))
      )

      collection
        .aggregate[MonthlyReconciliationReportCallback](pipeline)
        .headOption()
    }

  def upsertCallbackReceived(
    zReference:       String,
    taxYear:          String,
    month:            Int,
    expiresAt:        Instant,
    simulatedReceipt: Option[Instant] = None
  ): Future[Unit] = {
    val wallTime      = clock.instant()
    val callbackAt    = simulatedReceipt.getOrElse(wallTime).truncatedTo(MILLIS)
    val initialStatus = Codecs.toBson(MonthlyReconciliationReportCallbackStatus(MonthlyReconciliationReportState.CALLBACK_RECEIVED, callbackAt))
    val deadline      = BsonDateTime(expiresAt.toEpochMilli)
    val expiryUpdate = simulatedReceipt match {
      case None => Updates.setOnInsert(expiresAtField, deadline)
      case Some(received) =>
        val cleanupAt = wallTime.plusMillis(MILLIS.between(received, expiresAt))
        Updates.combine(
          Updates.setOnInsert(simulatedExpiryField, deadline),
          Updates.setOnInsert(expiresAtField, BsonDateTime(cleanupAt.toEpochMilli))
        )
    }
    val update = Updates.combine(Updates.setOnInsert(statusField, initialStatus), expiryUpdate)

    initialised.flatMap { _ =>
      collection
        .updateOne(
          Filters.and(
            Filters.equal(zReferenceField, zReference),
            Filters.equal(taxYearField, taxYear),
            Filters.equal(monthField, month)
          ),
          update,
          UpdateOptions().upsert(true)
        )
        .toFuture()
        .map { result =>
          if (!result.wasAcknowledged()) {
            throw new IllegalStateException("Mongo upsert was not acknowledged")
          }
          ()
        }
    }
  }

  def deleteByZReferences(zReferences: List[String]): Future[Unit] =
    delete(Filters.in(zReferenceField, zReferences*))

  private def delete(filter: Bson): Future[Unit] =
    collection.deleteMany(filter).toFuture().map { result =>
      if (!result.wasAcknowledged()) {
        throw new IllegalStateException("Mongo delete was not acknowledged")
      }
      ()
    }
}
