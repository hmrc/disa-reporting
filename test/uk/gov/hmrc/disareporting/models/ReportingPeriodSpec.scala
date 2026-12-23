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

package uk.gov.hmrc.disareporting.models

import play.api.libs.json.Json
import org.scalatest.matchers.must.Matchers.mustBe
import uk.gov.hmrc.disareporting.utils.BaseSpec

import java.time.Instant

class ReportingPeriodSpec extends BaseSpec {

  private def period(end: String, resolvedAt: String): ReportingPeriod =
    ReportingPeriod(
      "2026-27",
      9,
      Instant.parse("2050-04-20T00:00:00Z"),
      Instant.parse(end),
      Instant.parse(resolvedAt)
    )

  "ReportingPeriod.nextReportingWindowEnd" should {
    "preserve the supplied end when resolution is before or at it" in {
      period("2050-05-19T23:59:59Z", "2050-05-19T23:59:58Z").nextReportingWindowEnd mustBe
        Instant.parse("2050-05-19T23:59:59Z")
      period("2050-05-19T23:59:59Z", "2050-05-19T23:59:59Z").nextReportingWindowEnd mustBe
        Instant.parse("2050-05-19T23:59:59Z")
    }

    "advance monthly from the original closing date across short months" in {
      period("2050-01-31T23:59:59Z", "2050-02-01T00:00:00Z").nextReportingWindowEnd mustBe
        Instant.parse("2050-02-28T23:59:59Z")
      period("2050-01-31T23:59:59Z", "2050-03-01T00:00:00Z").nextReportingWindowEnd mustBe
        Instant.parse("2050-03-31T23:59:59Z")
      period("2048-01-31T23:59:59Z", "2048-02-01T00:00:00Z").nextReportingWindowEnd mustBe
        Instant.parse("2048-02-29T23:59:59Z")
      period("2048-01-31T23:59:59Z", "2048-03-01T00:00:00Z").nextReportingWindowEnd mustBe
        Instant.parse("2048-03-31T23:59:59Z")
    }

    "decode the legacy status response without requiring a locally-derived field" in {
      val response =
        """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-04-20T00:00:00Z","reportingWindowEnd":"2050-05-19T23:59:59Z","resolvedAt":"2050-05-19T23:59:59Z","extra":"allowed"}"""
      Json.parse(response).as[ReportingPeriod].nextReportingWindowEnd mustBe
        Instant.parse("2050-05-19T23:59:59Z")
    }

    "reject inverted window bounds" in {
      val response =
        """{"taxYear":"2026-27","month":9,"reportingWindowStart":"2050-05-20T00:00:00Z","reportingWindowEnd":"2050-05-19T23:59:59Z","resolvedAt":"2050-05-19T23:59:59Z"}"""
      Json.parse(response).validate[ReportingPeriod].isError mustBe true
    }
  }
}
