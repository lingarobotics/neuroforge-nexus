# Notice termination timer

This Java 25 Azure Function runs once daily and calls the protected Spring endpoint
`POST /api/v1/internal/notices/terminate-due`. The default NCRONTAB schedule,
`0 30 18 * * *`, runs at 18:30 UTC (00:00 in India Standard Time on the following
calendar day). Azure Functions timer schedules are interpreted in UTC unless an
explicit time-zone setting is supported by the selected host.

The function requests a Keycloak token from
`{KEYCLOAK_BASE_URL}/realms/{KEYCLOAK_REALM}/protocol/openid-connect/token` with
the OAuth 2.0 client-credentials grant. It sends the token only in the API request's
Authorization header. The client secret is read only from the
`KEYCLOAK_CLIENT_SECRET` application setting, which production deployments
resolve from Key Vault using the Function's managed identity. HTTP and
credential-bearing endpoint URLs are rejected. HTTP error bodies, token responses,
credentials, and authorization headers are never logged or included in thrown
error messages. A token or termination request with a non-2xx response fails the
timer invocation.

Configure these Function App settings:

| Setting | Purpose |
| --- | --- |
| `KEYCLOAK_BASE_URL` | Keycloak origin, such as `https://identity.example.com` |
| `KEYCLOAK_REALM` | Realm containing the confidential scheduler client |
| `KEYCLOAK_CLIENT_ID` | Client ID, matching the backend's `notice.timer.client-id` |
| `KEYCLOAK_CLIENT_SECRET` | Client secret; use a Key Vault reference in deployed environments |
| `NOTICE_TERMINATION_API_URL` | Full HTTPS URL ending in `/api/v1/internal/notices/terminate-due` |
| `NOTICE_TERMINATION_CRON` | Optional six-field NCRONTAB schedule; default is `0 30 18 * * *` |

Use a dedicated confidential Keycloak client with service-account access and
grant it only the backend authorization required for this endpoint. Keep the
backend URL private/restricted where possible. The timer validates HTTPS for
Keycloak and backend URLs before sending client credentials or bearer tokens.
The timer may run again after a host restart,
so the backend operation should remain idempotent.

Run the local HTTP-stub tests from this directory:

```powershell
mvn test
```

The tests bind only to loopback and do not call Azure, Keycloak, or Brevo.
For Azure host deployment instructions and the Bicep template, see
`../../infra/azure/README.md`.

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
