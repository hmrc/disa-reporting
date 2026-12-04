
# disa-reporting

This is the backend service for reconciliation reporting in Manage ISAs.

`disa-returns` retrieves reports through this internal endpoint:

```http
GET /monthly/:zReference/:taxYear/:month/results?cursor=:cursor&limit=:limit
```

Reporting forwards the same path to its HIP target and passes pagination and error responses back to Returns.
`cursor` is optional and `limit` defaults to 200.
Reporting listens on port `12107` locally. Its HIP target is set under `microservice.services.hip` and defaults to
`http://localhost:12109` for local runs.
HIP requests use `Authorization: Bearer <token>` from `microservice.services.hip.monthlyReconciliationReportBearerToken`,
which defaults to `test-bearer`.

### License

This code is open source software licensed under the [Apache 2.0 License]("http://www.apache.org/licenses/LICENSE-2.0.html").
