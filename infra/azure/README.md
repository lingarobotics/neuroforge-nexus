# Azure notice-termination Function deployment

`notice-termination-timer.bicep` describes a Linux Azure Functions v4 app on an
Elastic Premium (EP1) plan, configured for the Java 25 runtime and backed by a
private StorageV2 account for Functions host/timer state. The Premium plan is
chosen rather than Linux Consumption so the app is not tied to Consumption's
lower Java runtime ceiling. The Function requires Java 25 support in the target
Azure region and subscription; confirm that the selected Azure Functions host
offers the `JAVA|25` stack before deploying. If it is not exposed there, use a
Java 25-capable Functions custom-container host and adapt the app stack setting
instead of silently downgrading the runtime.

The template is infrastructure-as-code only. It has not been deployed and does
not provision resources. It defines the HTTPS-only Function App, a dedicated
Premium plan, and a TLS 1.2/private-blob StorageV2 account. The host storage
connection uses a dedicated user-assigned identity for the timer's schedule
monitor. The identity receives only the required blob, queue, and table data
roles. Network access to Keycloak and the backend must be available from the
Function App; add
private networking and restrictive ingress/egress rules according to the
environment's network design.

## Settings and security

The template requires an existing Key Vault configured for Azure RBAC and a
secret named by `keyVaultClientSecretName` (default
`notice-timer-client-secret`). It grants the Function App's dedicated
user-assigned identity the Key Vault Secrets User role and supplies
`KEYCLOAK_CLIENT_SECRET` as a Key Vault reference, not as a deployment parameter
or literal app setting.
Never put the secret value in source control, a checked-in `.bicepparam` file,
command-line history, build output, or logs. Ensure the vault's network rules
allow the Function App to resolve the reference.

The Function App uses identity-based `AzureWebJobsStorage` settings rather than
a storage account key. Its managed identity receives only the host storage
data roles required for timer state. Keycloak and backend endpoints are
validated as HTTPS URLs at invocation time; HTTP URLs and URLs containing
embedded credentials are rejected.

Create a dedicated confidential Keycloak service client. Its client ID must
match the backend's `notice.timer.client-id` setting (defaults to
`neuroforge-notice-scheduler`). Configure the Function's Keycloak origin, realm,
client ID, existing Key Vault name and secret name, full Spring endpoint URL,
and six-field UTC cron setting as parameters. The backend must accept the
client-credentials token and authorize its `azp` claim for this operation.

The default schedule `0 30 18 * * *` executes daily at 18:30 UTC (00:00 IST on
the next local date). Timer schedules use UTC unless the host timezone is
explicitly configured; keep the UTC schedule if that is the agreed IST cutoff.

## Build and deploy (when approved)

No Azure provisioning or endpoint calls are performed by local tests. Build
and test the Function from the repository root:

```powershell
Push-Location azure-functions\notice-termination-timer
mvn test
# Requires Azure Functions Core Tools v4 on the build agent:
mvn package
Pop-Location
```

The Maven package goal uses the locally installed Azure Functions Core Tools
to prepare the deployable Function artifact; it does not deploy to Azure.
Install Core Tools v4 on the build agent before packaging.

Validate the template without deploying, if the Bicep CLI is installed:

```powershell
bicep build infra\azure\notice-termination-timer.bicep
```

After review and authorization to deploy, create/select a resource group and
deploy the Bicep file with values for all required non-secret parameters.
Provision the Key Vault secret separately through the approved secret-management
process. Publish the generated Function package using an approved CI/CD or
Azure Functions deployment workflow. Do not deploy this template as part of
local validation.

The Function fails its invocation for token acquisition or endpoint non-2xx
responses, and it does not log token/secret material or error response bodies.
Timer invocations can recur after host restarts; preserve backend idempotency
and monitor invocation failures through the platform's protected telemetry.

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
