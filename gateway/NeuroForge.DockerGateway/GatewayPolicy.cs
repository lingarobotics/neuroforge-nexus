using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace NeuroForge.DockerGateway;

/// <summary>
/// Independent read-only allowlist and request-validation policy for the Windows Docker Desktop gateway.
/// Denies all mutating operations, raw logs, exec/attach, builds, pulls, and arbitrary forwarding.
/// </summary>
public static partial class GatewayPolicy
{
    private static readonly HashSet<string> SupportedApiVersions = new(StringComparer.Ordinal)
    {
        "1.43", "1.44", "1.45", "1.46", "1.47"
    };

    [GeneratedRegex("^(sha256:)?[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}$", RegexOptions.CultureInvariant)]
    private static partial Regex DockerIdPattern();

    public sealed record ValidatedUpstreamRequest(string UpstreamPathAndQuery, bool IsEventStream);

    public static bool TryValidateRequest(
        string method,
        string rawPath,
        IQueryCollection query,
        out ValidatedUpstreamRequest? validated,
        out string denialReason)
    {
        validated = null;

        if (!HttpMethods.IsGet(method))
        {
            denialReason = "Only read-only GET operations are permitted";
            return false;
        }

        if (string.IsNullOrEmpty(rawPath) || rawPath.Contains("..", StringComparison.Ordinal) || rawPath.Contains('%'))
        {
            denialReason = "Ambiguous or encoded path rejected";
            return false;
        }

        string trimmed = rawPath.TrimEnd('/');
        if (trimmed == "/version")
        {
            if (query.Count > 0)
            {
                denialReason = "Unexpected query parameters on /version";
                return false;
            }
            validated = new ValidatedUpstreamRequest("/version", false);
            denialReason = string.Empty;
            return true;
        }

        string[] parts = trimmed.Split('/', StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length < 2 || !parts[0].StartsWith('v'))
        {
            denialReason = "Unsupported Docker API route";
            return false;
        }

        string apiVersion = parts[0][1..];
        if (!SupportedApiVersions.Contains(apiVersion))
        {
            denialReason = "Unsupported Docker API version";
            return false;
        }

        // /{v}/info
        if (parts.Length == 2 && parts[1] == "info" && query.Count == 0)
        {
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/info", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/system/df
        if (parts.Length == 3 && parts[1] == "system" && parts[2] == "df" && query.Count == 0)
        {
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/system/df", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/containers/json?all=true|false
        if (parts.Length == 3 && parts[1] == "containers" && parts[2] == "json")
        {
            if (!TryValidateBooleanQueryOnly(query, "all", out string qs))
            {
                denialReason = "Unsupported query parameter on containers/json";
                return false;
            }
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/containers/json{qs}", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/images/json?all=true|false
        if (parts.Length == 3 && parts[1] == "images" && parts[2] == "json")
        {
            if (!TryValidateBooleanQueryOnly(query, "all", out string qs))
            {
                denialReason = "Unsupported query parameter on images/json";
                return false;
            }
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/images/json{qs}", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/containers/{id}/json
        if (parts.Length == 4 && parts[1] == "containers" && parts[3] == "json" && query.Count == 0)
        {
            if (!DockerIdPattern().IsMatch(parts[2]))
            {
                denialReason = "Invalid container identifier";
                return false;
            }
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/containers/{parts[2]}/json", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/containers/{id}/stats?stream=false&one-shot=true
        if (parts.Length == 4 && parts[1] == "containers" && parts[3] == "stats")
        {
            if (!DockerIdPattern().IsMatch(parts[2]))
            {
                denialReason = "Invalid container identifier";
                return false;
            }
            if (!string.Equals(query["stream"], "false", StringComparison.Ordinal))
            {
                denialReason = "Streaming stats are prohibited; stream=false is required";
                return false;
            }
            validated = new ValidatedUpstreamRequest(
                $"/v{apiVersion}/containers/{parts[2]}/stats?stream=false&one-shot=true", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/images/{id}/json
        if (parts.Length == 4 && parts[1] == "images" && parts[3] == "json" && query.Count == 0)
        {
            if (!DockerIdPattern().IsMatch(parts[2]))
            {
                denialReason = "Invalid image identifier";
                return false;
            }
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/images/{parts[2]}/json", false);
            denialReason = string.Empty;
            return true;
        }

        // /{v}/events?since=...&until=...
        if (parts.Length == 2 && parts[1] == "events")
        {
            if (!long.TryParse(query["since"], out long since) || !long.TryParse(query["until"], out long until)
                || until < since || (until - since) > 3600)
            {
                denialReason = "Events require bounded integer since/until window (<= 3600s)";
                return false;
            }
            validated = new ValidatedUpstreamRequest($"/v{apiVersion}/events?since={since}&until={until}", true);
            denialReason = string.Empty;
            return true;
        }

        denialReason = "Docker operation is not on the read-only allowlist";
        return false;
    }

    private static bool TryValidateBooleanQueryOnly(IQueryCollection query, string key, out string queryString)
    {
        queryString = string.Empty;
        if (query.Count == 0)
        {
            return true;
        }
        if (query.Count > 1 || !query.TryGetValue(key, out var values) || values.Count != 1)
        {
            return false;
        }
        string? v = values[0];
        if (!string.Equals(v, "true", StringComparison.Ordinal) && !string.Equals(v, "false", StringComparison.Ordinal))
        {
            return false;
        }
        queryString = $"?{key}={v}";
        return true;
    }

    public static byte[] SanitizeContainerInspection(byte[] payload)
    {
        var node = JsonNode.Parse(payload);
        if (node is JsonObject obj && obj["Config"] is JsonObject cfg)
        {
            cfg.Remove("Env");
            cfg.Remove("Cmd");
            cfg.Remove("Entrypoint");
        }
        return JsonSerializer.SerializeToUtf8Bytes(node);
    }
}
