
# disa-reporting

This is the backend service for reconciliation reporting in Manage ISAs.

## Reconciliation results

```http
GET /monthly/:zReference/:taxYear/:month/results?cursor=:cursor&limit=:limit
```

Reporting forwards the same path to its HIP target and passes pagination and error responses back to Returns.
`cursor` is optional and `limit` defaults to 200; successful requests return `200` with reconciliation results.
Reporting listens on port `12107` locally. Its HIP target is set under `microservice.services.hip` and defaults to
`http://localhost:12109` for local runs.
HIP requests use `Authorization: Bearer <token>` from `microservice.services.hip.monthlyReconciliationReportBearerToken`,
which defaults to `test-bearer`.

### Reconciliation callback

Reporting accepts the callback with HTTP Basic Auth and no request body, then returns `204` after logging and storing report
readiness for the current Submission period. Minimal request:

```http
POST /monthly/Z1234/callbacks/reconciliation/
Authorization: Basic <base64(username:password)>
```

Callback report readiness expires at the reporting-window close supplied by Submission when it is still current.
If resolution is after that close, Reporting derives the first monthly recurrence of the supplied UTC closing date/time
at or after resolution.

Errors use the standard JSON shape `{"code":"...","message":"..."}`, for example:
`400 {"code":"INVALID_Z_REFERENCE","message":"Invalid Z-Reference"}`,
`401 {"code":"UNAUTHORIZED","message":"Unauthorized"}`, and
`403 {"code":"FORBIDDEN","message":"Forbidden"}`.
Failures may also return `502 REPORTING_STATUS_UNAVAILABLE` or
`500 INTERNAL_SERVER_ERROR` in the same JSON shape.

### Read a stored reconciliation callback

```http
GET /monthly/:zReference/callbacks/reconciliation/latest
```

For example: `GET /monthly/Z1234/callbacks/reconciliation/latest`. Reporting normalises the Z-Reference and returns
the newest reporting period with an unexpired callback. A `200` response contains `zReference`, `taxYear`, numeric
`month`, `status` (`state` and UTC ISO 8601 `date`), and UTC ISO 8601 `expiresAt`.

When no unexpired callback exists, the endpoint returns `404 CALLBACK_NOT_FOUND`. An invalid reference returns
`400 INVALID_Z_REFERENCE`. General failures return `500 INTERNAL_SERVER_ERROR`. Errors use the standard
`{"code":"...","message":"..."}` shape.

### Test-only reporting clock

Start both Reporting and Submission with `-Dapplication.router=testOnlyDoNotUseInAppConf.Routes`.
Set the client date with `PUT /disa-returns-submission/test-only/overrides` on Submission (local port 12103).

```json
{"zReferences":["Z1234"],"clock":{"date":"2020-10-20"}}
```

Send the callback for Z1234. Submission supplies September as the report month and Reporting stores the receipt
at the simulated time. Change the same override to 2020-11-08 and read the latest callback. With the default
window, the report expires on 19 November (11 days left). On 20 November the same lookup returns 404.

The test router reads Submission's per-client override on each lookup. A null clock uses system time.
A failed override request fails the lookup. MongoDB still runs on real time, so the test router stores the
simulated deadline separately and schedules TTL cleanup after the equivalent elapsed time. Production uses
the system clock and the existing TTL deadline without calling the overrides endpoint.

Clean up the callback and send `{"zReferences":["Z1234"]}` to
`POST /disa-returns-submission/test-only/overrides/delete` after each test. Repeated callbacks for the same
client and period preserve the first receipt and expiry.

### Test-only callback

With the test router enabled, send one or more Z-references after setting the Submission clock
and before advancing it for the portal check. The body has the same shape as the cleanup request.

```sh
curl -i -X POST http://localhost:12107/test-only/monthly/callbacks/reconciliation/ \
  -H 'Content-Type: application/json' \
  -d '{"zReferences":["Z1234","Z5678"]}'
```

In Bruno, run `test-only/monthly/02-204-invoke-callback` with the Local environment.
It uses `zReference` and `secondZReference`. For one client, remove the second entry from the request body.
Use the same list in the cleanup request after the test.

Reporting rejects empty or invalid lists with 400 before processing any callbacks. It normalises and
deduplicates references, then runs the standard callback service for one client at a time in request order.
Each client uses its own Submission reporting period.

A successful batch returns 204. Successful writes are retained if other callbacks fail. A storage
failure returns 500, otherwise a Submission failure returns 502. Both include `failedZReferences`
so you can retry just those references. For example, if only Z5678 fails, the response might be

```json
{"code":"REPORTING_STATUS_UNAVAILABLE","message":"Reporting status unavailable","failedZReferences":["Z5678"]}
```

The test endpoint requires no HIP credentials. The production router returns 404 for this test path.
The standard callback still requires Basic authentication on both routers.

### Test-only callback cleanup

`POST /test-only/monthly/callbacks/reconciliation/cleanup` is a test-only endpoint with no auth. Pass a list of Z-References;
it returns `204` after deleting all periods for those references, or `400` for an empty list or any invalid Z-Reference.

```http
POST /test-only/monthly/callbacks/reconciliation/cleanup
Content-Type: application/json

{"zReferences":["Z1234"]}
```

For cleanup, start Reporting with `sbt -Dapplication.router=testOnlyDoNotUseInAppConf.Routes run`. The monthly cleanup
Bruno request removes callback records for its configured `zReference`.

### Local Bruno setup

Open `bruno/` and select the `Local` environment. Before requesting results, the reconciliation-results request generates
a small fixture in the local HIP stub, replacing any fixture for that Z-Reference. Local Bruno variables `STUB_BASE`
(`http://localhost:12109`) and `hipBearerToken` (`test-bearer`) match the local HIP defaults.
A callback needs local MongoDB, Submission returning `taxYear`, `month`, `reportingWindowStart`, `reportingWindowEnd`,
and `resolvedAt`, and Internal Auth with its test router enabled.

In `monthly/get-reconciliation-report-callback`, the existing callback POST is reused before the successful lookup. Set
`zReference`, `hipUsername` and `hipPassword` as for other callback requests. Set `expectedCallbackTaxYear` and
numeric `expectedCallbackMonth` to the period returned by Submission, and `missingCallbackZReference` to a valid,
unused six-digit Z-Reference. Run the folder in order, or from `bruno/` run
`bru run monthly/get-reconciliation-report-callback --env Local`.

### License

This code is open source software licensed under the [Apache 2.0 License]("http://www.apache.org/licenses/LICENSE-2.0.html").
