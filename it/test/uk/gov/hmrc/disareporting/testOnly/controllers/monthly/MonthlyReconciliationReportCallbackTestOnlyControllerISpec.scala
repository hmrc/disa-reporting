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

package uk.gov.hmrc.disareporting.testOnly.controllers.monthly

import org.mongodb.scala.ObservableFuture
import play.api.http.HeaderNames.CONTENT_TYPE
import play.api.http.MimeTypes.JSON
import play.api.libs.json.Json
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.disareporting.BaseISpec
import uk.gov.hmrc.disareporting.utils.Constants.*

import java.time.Instant

class MonthlyReconciliationReportCallbackTestOnlyControllerISpec extends BaseISpec {

  override protected def configOverrides: Map[String, Any] =
    Map("application.router" -> "testOnlyDoNotUseInAppConf.Routes")

  "POST /test-only/monthly/callbacks/reconciliation/cleanup" should {
    "normalise and deduplicate references, delete all matching periods, preserve unrelated records, and be idempotent" in {
      val expiresAt = Instant.parse("2050-05-19T23:59:59Z")
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z9876", "2026-27", 10, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived("Z4321", "2026-27", 9, expiresAt))
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, expiresAt))

      val request = FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
        .withJsonBody(Json.obj("zReferences" -> Json.arr(" z9876 ", "Z9876", " z4321 ")))
      status(route(app, request).get) mustBe NO_CONTENT
      val remaining = await(reconciliationReportCallbackRepository.collection.find().toFuture())
      remaining.map(row => (row.zReference, row.taxYear, row.month)) mustBe
        Seq((testZReference, "2026-27", 9))
      status(route(app, request).get) mustBe NO_CONTENT
      await(reconciliationReportCallbackRepository.collection.find().toFuture()) mustBe remaining
    }

    "reject an invalid reference in an otherwise valid batch without deleting any records" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withJsonBody(Json.obj("zReferences" -> Json.arr(testZReference, "invalid")))
      ).get
      status(result) mustBe BAD_REQUEST
      contentAsJson(result) mustBe Json.obj(
        errorCodeField    -> invalidZReferenceCode,
        errorMessageField -> invalidZReferenceMessage
      )
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }

    "reject an empty list without deleting any records" in {
      await(
        reconciliationReportCallbackRepository.upsertCallbackReceived(
          testZReference,
          "2026-27",
          9,
          Instant.parse("2050-05-19T23:59:59Z")
        )
      )
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withJsonBody(Json.obj("zReferences" -> Json.arr()))
      ).get
      status(result) mustBe BAD_REQUEST
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }

    "reject malformed JSON without deleting any records" in {
      await(reconciliationReportCallbackRepository.upsertCallbackReceived(testZReference, "2026-27", 9, Instant.parse("2050-05-19T23:59:59Z")))
      val result = route(
        app,
        FakeRequest(POST, "/test-only/monthly/callbacks/reconciliation/cleanup")
          .withHeaders(CONTENT_TYPE -> JSON)
          .withBody("{")
      ).get
      status(result) mustBe BAD_REQUEST
      await(reconciliationReportCallbackRepository.collection.find().toFuture()).map(_.zReference) mustBe Seq(testZReference)
    }
  }
}
