using Microsoft.AspNetCore.Http;
using Xunit;

namespace NeuroForge.DockerGateway.Tests;

public class GatewayPolicyTests
{
    [Theory]
    [InlineData("GET", "/version")]
    [InlineData("GET", "/v1.43/info")]
    [InlineData("GET", "/v1.47/containers/json")]
    [InlineData("GET", "/v1.43/containers/abc123def456/json")]
    [InlineData("GET", "/v1.43/images/json")]
    [InlineData("GET", "/v1.43/images/sha256:0123456789abcdef/json")]
    [InlineData("GET", "/v1.43/system/df")]
    public void AllowsReadOnlyMonitoringRoutes(string method, string path)
    {
        var ok = GatewayPolicy.TryValidateRequest(method, path, new QueryCollection(), out var validated, out _);
        Assert.True(ok);
        Assert.NotNull(validated);
    }

    [Theory]
    [InlineData("POST", "/v1.43/containers/create")]
    [InlineData("POST", "/v1.43/containers/abc/start")]
    [InlineData("POST", "/v1.43/containers/abc/stop")]
    [InlineData("POST", "/v1.43/containers/abc/exec")]
    [InlineData("DELETE", "/v1.43/containers/abc")]
    [InlineData("POST", "/v1.43/images/create")]
    [InlineData("GET", "/v1.43/containers/abc/logs")]
    [InlineData("GET", "/v1.43/containers/abc/archive")]
    [InlineData("GET", "/v1.43/containers/../secrets/json")]
    [InlineData("GET", "/v1.40/info")]
    public void DeniesMutatingAndUnsafeRoutes(string method, string path)
    {
        var ok = GatewayPolicy.TryValidateRequest(method, path, new QueryCollection(), out _, out _);
        Assert.False(ok);
    }

    [Fact]
    public void RequiresNonStreamingStatsAndBoundedEventWindow()
    {
        var badStats = new QueryCollection(new Dictionary<string, Microsoft.Extensions.Primitives.StringValues>
        {
            ["stream"] = "true"
        });
        Assert.False(GatewayPolicy.TryValidateRequest("GET", "/v1.43/containers/abc/stats", badStats, out _, out _));

        var okStats = new QueryCollection(new Dictionary<string, Microsoft.Extensions.Primitives.StringValues>
        {
            ["stream"] = "false"
        });
        Assert.True(GatewayPolicy.TryValidateRequest("GET", "/v1.43/containers/abc/stats", okStats, out _, out _));

        var unboundedEvents = new QueryCollection(new Dictionary<string, Microsoft.Extensions.Primitives.StringValues>
        {
            ["since"] = "1000",
            ["until"] = "999999"
        });
        Assert.False(GatewayPolicy.TryValidateRequest("GET", "/v1.43/events", unboundedEvents, out _, out _));
    }

    [Fact]
    public void StripsSensitiveConfigFieldsFromContainerInspection()
    {
        byte[] raw = System.Text.Encoding.UTF8.GetBytes(
            "{\"Id\":\"abc\",\"Config\":{\"Image\":\"nginx\",\"Env\":[\"SECRET=123\"],\"Cmd\":[\"sh\"],\"Entrypoint\":[\"/init\"]}}");
        string sanitized = System.Text.Encoding.UTF8.GetString(GatewayPolicy.SanitizeContainerInspection(raw));
        Assert.Contains("\"Image\":\"nginx\"", sanitized);
        Assert.DoesNotContain("SECRET=123", sanitized);
        Assert.DoesNotContain("\"Env\"", sanitized);
        Assert.DoesNotContain("\"Cmd\"", sanitized);
        Assert.DoesNotContain("\"Entrypoint\"", sanitized);
    }
}
