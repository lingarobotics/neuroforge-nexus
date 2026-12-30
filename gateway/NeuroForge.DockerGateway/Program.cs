
using System.IO.Pipes;
using System.Net;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;
using System.Text.Json.Nodes;
using Microsoft.AspNetCore.Authentication.Certificate;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.AspNetCore.Server.Kestrel.Https;
using NeuroForge.DockerGateway;

var builder = WebApplication.CreateBuilder(args);

var section = builder.Configuration.GetSection("Gateway");
string listenIp = section["ListenAddress"] ?? "127.0.0.1";

if (!IPAddress.TryParse(listenIp, out var ip) || !IPAddress.IsLoopback(ip))
{
    throw new InvalidOperationException(
        "Gateway ListenAddress must be a loopback IP address (127.0.0.1 or ::1).");
}

int listenPort = section.GetValue("ListenPort", 23760);
string pipeName = section["NamedPipeName"] ?? "dockerDesktopLinuxEngine";
long maxResponseBytes = section.GetValue("MaxResponseBytes", 10L * 1024 * 1024);
int timeoutSeconds = section.GetValue("UpstreamTimeoutSeconds", 10);
string serverCertPath = section["ServerCertificatePath"] ?? "";
string serverKeyPath = section["ServerCertificateKeyPath"] ?? "";
string clientCaPath = section["ClientCaCertificatePath"] ?? "";

var allowedThumbprints =
    section.GetSection("AllowedClientThumbprints").Get<string[]>() ?? [];

var allowedSet = new HashSet<string>(
    allowedThumbprints,
    StringComparer.OrdinalIgnoreCase);

// Load the PEM certificate and import its private key into a persistent
// Windows user key store. Schannel cannot use the ephemeral private key
// produced directly by CreateFromPemFile for this Kestrel server.
X509Certificate2? serverCertificate = null;

if (!string.IsNullOrWhiteSpace(serverCertPath)
    && !string.IsNullOrWhiteSpace(serverKeyPath))
{
    using var pemCertificate =
        X509Certificate2.CreateFromPemFile(serverCertPath, serverKeyPath);

    string temporaryPfxPassword =
        Convert.ToBase64String(RandomNumberGenerator.GetBytes(32));

    byte[] pfxBytes = pemCertificate.Export(
        X509ContentType.Pfx,
        temporaryPfxPassword);

    try
    {
        serverCertificate = X509CertificateLoader.LoadPkcs12(
            pfxBytes,
            temporaryPfxPassword,
            X509KeyStorageFlags.UserKeySet
                | X509KeyStorageFlags.PersistKeySet
                | X509KeyStorageFlags.Exportable);
    }
    finally
    {
        CryptographicOperations.ZeroMemory(pfxBytes);
    }
}
else
{
    throw new InvalidOperationException(
        "Gateway server certificate and private key paths must both be configured.");
}

if (!serverCertificate.HasPrivateKey)
{
    serverCertificate.Dispose();

    throw new InvalidOperationException(
        "Gateway server certificate was loaded without its private key.");
}

builder.WebHost.ConfigureKestrel(kestrel =>
{
    kestrel.Limits.MaxRequestBodySize = 0;

    kestrel.Listen(ip, listenPort, listenOptions =>
    {
        listenOptions.UseHttps(https =>
        {
            https.ServerCertificate = serverCertificate;
            https.SslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13;
            https.ClientCertificateMode = ClientCertificateMode.RequireCertificate;

            https.ClientCertificateValidation = (cert, chain, errors) =>
            {
                if (cert is null
                    || allowedSet.Count == 0
                    || !allowedSet.Contains(cert.Thumbprint))
                {
                    return false;
                }

                if (!string.IsNullOrWhiteSpace(clientCaPath))
                {
                    using var customChain = new X509Chain();
                    using var clientCaCert =
                        X509CertificateLoader.LoadCertificateFromFile(clientCaPath);

                    customChain.ChainPolicy.RevocationMode =
                        X509RevocationMode.NoCheck;

                    customChain.ChainPolicy.TrustMode =
                        X509ChainTrustMode.CustomRootTrust;

                    customChain.ChainPolicy.CustomTrustStore.Add(clientCaCert);

                    customChain.ChainPolicy.ApplicationPolicy.Add(
                        new Oid("1.3.6.1.5.5.7.3.2"));

                    return customChain.Build(cert);
                }

                return errors == System.Net.Security.SslPolicyErrors.None;
            };
        });
    });
});

builder.Services
    .AddAuthentication(CertificateAuthenticationDefaults.AuthenticationScheme)
    .AddCertificate(options =>
    {
        options.AllowedCertificateTypes = CertificateTypes.Chained;
        options.RevocationMode = X509RevocationMode.NoCheck;

        if (!string.IsNullOrWhiteSpace(clientCaPath))
        {
            options.ChainTrustValidationMode =
                X509ChainTrustMode.CustomRootTrust;

            options.CustomTrustStore.Add(
                X509CertificateLoader.LoadCertificateFromFile(clientCaPath));
        }

        options.Events = new CertificateAuthenticationEvents
        {
            OnCertificateValidated = context =>
            {
                if (allowedSet.Count == 0
                    || !allowedSet.Contains(context.ClientCertificate.Thumbprint))
                {
                    context.Fail(
                        "Client certificate thumbprint is not authorized.");

                    return Task.CompletedTask;
                }

                context.Success();
                return Task.CompletedTask;
            }
        };
    });

builder.Services.AddAuthorization();

builder.Services.AddRateLimiter(options =>
    options.AddFixedWindowLimiter("gateway", limiter =>
    {
        limiter.PermitLimit = 60;
        limiter.Window = TimeSpan.FromSeconds(10);
        limiter.QueueLimit = 8;
    }));

builder.Services.AddSingleton(_ =>
{
    var handler = new SocketsHttpHandler
    {
        AllowAutoRedirect = false,
        MaxConnectionsPerServer = 8,

        ConnectCallback = async (_, cancellationToken) =>
        {
            var stream = new NamedPipeClientStream(
                ".",
                pipeName,
                PipeDirection.InOut,
                PipeOptions.Asynchronous);

            await stream.ConnectAsync(cancellationToken);
            return stream;
        }
    };

    return new HttpClient(handler)
    {
        BaseAddress = new Uri("http://localhost"),
        Timeout = TimeSpan.FromSeconds(timeoutSeconds)
    };
});

var app = builder.Build();

app.Lifetime.ApplicationStopped.Register(
    () => serverCertificate.Dispose());

app.UseAuthentication();
app.UseAuthorization();
app.UseRateLimiter();

app.Map("{**catchAll}", async (HttpContext ctx, HttpClient pipeClient) =>
{
    if (!GatewayPolicy.TryValidateRequest(
            ctx.Request.Method,
            ctx.Request.Path.Value ?? "/",
            ctx.Request.Query,
            out var validated,
            out string denialReason)
        || validated is null)
    {
        ctx.Response.StatusCode = StatusCodes.Status403Forbidden;

        await ctx.Response.WriteAsJsonAsync(
            new { error = denialReason });

        return;
    }

    using var upstreamRequest = new HttpRequestMessage(
        HttpMethod.Get,
        validated.UpstreamPathAndQuery);

    using var upstreamResponse = await pipeClient.SendAsync(
        upstreamRequest,
        HttpCompletionOption.ResponseHeadersRead,
        ctx.RequestAborted);

    ctx.Response.StatusCode = (int)upstreamResponse.StatusCode;
    ctx.Response.ContentType = "application/json; charset=utf-8";

    await using var stream =
        await upstreamResponse.Content.ReadAsStreamAsync(ctx.RequestAborted);

    using var memoryStream = new MemoryStream();

    byte[] buffer = new byte[16384];
    long total = 0;
    int read;

    while ((read = await stream.ReadAsync(buffer, ctx.RequestAborted)) > 0)
    {
        total += read;

        if (total > maxResponseBytes)
        {
            ctx.Response.StatusCode = StatusCodes.Status502BadGateway;

            await ctx.Response.WriteAsJsonAsync(
                new { error = "Upstream Docker response exceeded size limit" });

            return;
        }

        memoryStream.Write(buffer, 0, read);
    }

    byte[] payload = memoryStream.ToArray();

    // Prevent container environment variables and command configuration
    // from leaving the gateway in inspection responses.
    if (validated.UpstreamPathAndQuery.Contains(
            "/containers/",
            StringComparison.Ordinal)
        && validated.UpstreamPathAndQuery.EndsWith(
            "/json",
            StringComparison.Ordinal)
        && upstreamResponse.IsSuccessStatusCode)
    {
        payload = GatewayPolicy.SanitizeContainerInspection(payload);
    }

    await ctx.Response.Body.WriteAsync(payload, ctx.RequestAborted);
})
.RequireAuthorization()
.RequireRateLimiting("gateway");

app.Run();
