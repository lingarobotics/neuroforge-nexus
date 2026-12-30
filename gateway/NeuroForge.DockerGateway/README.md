# NeuroForge Docker Desktop Windows Gateway (.NET 10 LTS)

Loopback-only, mutually authenticated HTTPS gateway that exposes a **strictly read-only** subset of the Docker Engine API over the Windows Docker Desktop named pipe (`\\.\pipe\dockerDesktopLinuxEngine`).

## Security Controls
- **Loopback-only:** Refuses to start if `ListenAddress` is not `127.0.0.1` or `::1`.
- **Mandatory mTLS:** Requires a valid client certificate matching `ClientCaCertificatePath` and `AllowedClientThumbprints`.
- **Read-only allowlist:** Only `GET /version`, `/v{1.43..1.47}/info`, `/containers/json`, `/containers/{id}/json`, `/containers/{id}/stats?stream=false&one-shot=true`, `/images/json`, `/images/{id}/json`, `/system/df`, and bounded `/events` are permitted.
- **Sanitization:** Strips `Config.Env`, `Config.Cmd`, and `Config.Entrypoint` from container inspection responses before returning them.
- **Bounded responses & rate limiting:** Enforces `MaxResponseBytes` (10 MB default), `MaxRequestBodySize = 0`, and per-gateway fixed-window rate limiting.

## Build & Test (Requires .NET 10 SDK)
```powershell
dotnet test gateway/NeuroForge.DockerGateway.Tests/NeuroForge.DockerGateway.Tests.csproj
dotnet publish gateway/NeuroForge.DockerGateway/NeuroForge.DockerGateway.csproj -c Release
```
