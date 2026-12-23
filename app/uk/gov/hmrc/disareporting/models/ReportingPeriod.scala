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

import play.api.libs.json.*

import java.time.{Instant, YearMonth, ZoneOffset}
import java.time.temporal.ChronoUnit
import scala.util.Try

final case class ReportingPeriod(
  taxYear:              String,
  month:                Int,
  reportingWindowStart: Instant,
  reportingWindowEnd:   Instant,
  resolvedAt:           Instant
) {
  def nextReportingWindowEnd: Instant =
    ReportingPeriod.nextReportingWindowEnd(reportingWindowEnd, resolvedAt)
}

object ReportingPeriod {
  private val taxYearPattern = "[0-9]{4}-[0-9]{2}".r

  private def isValid(year: String, month: Int): Boolean =
    taxYearPattern.matches(year) && month >= 1 && month <= 12

  private[models] def nextReportingWindowEnd(windowEnd: Instant, resolvedAt: Instant): Instant =
    if (!resolvedAt.isAfter(windowEnd)) {
      windowEnd
    } else {
      val windowEndUtc             = windowEnd.atZone(ZoneOffset.UTC)
      val windowEndMonthUtc        = YearMonth.from(windowEndUtc)
      val resolvedAtMonthUtc       = YearMonth.from(resolvedAt.atZone(ZoneOffset.UTC))
      val monthsUntilResolved      = ChronoUnit.MONTHS.between(windowEndMonthUtc, resolvedAtMonthUtc)
      val windowEndInResolvedMonth = windowEndUtc.plusMonths(monthsUntilResolved).toInstant

      if (windowEndInResolvedMonth.isBefore(resolvedAt)) {
        windowEndUtc.plusMonths(monthsUntilResolved + 1).toInstant
      } else {
        windowEndInResolvedMonth
      }
    }

  private implicit val instantReads: Reads[Instant] = Reads {
    case JsString(value) =>
      Try(Instant.parse(value)).fold(_ => JsError("error.expected.instant"), JsSuccess(_))
    case _ => JsError("error.expected.jsstring")
  }

  implicit val reads: Reads[ReportingPeriod] =
    Json.reads[ReportingPeriod].filter(JsonValidationError("Invalid Submission reporting period")) { period =>
      isValid(period.taxYear, period.month) &&
      !period.reportingWindowStart.isAfter(period.reportingWindowEnd)
    }
}
