package com.neuroforge.nexus.cicd.security;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import javax.net.ssl.SSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * Validates outbound HTTP/HTTPS destinations against SSRF, DNS rebinding,
 * unsafe redirects, and unapproved private-network access.
 */
@Service
public class OutboundConnectionGuard {
    private static final Set<String> METADATA_HOSTS = Set.of(
            "169.254.169.254",
            "metadata.google.internal",
            "metadata.goog"
    );

    private final CicdProperties properties;

    public OutboundConnectionGuard(CicdProperties properties) {
        this.properties = properties;
    }

    /**
     * Validates a target URL before registration or outbound connection.
     *
     * @param rawUrl target base URL
     * @param privateHostApproved whether an administrator has explicitly approved private-network access
     * @return validated normalized URI
     */
    public URI validateDestination(String rawUrl, boolean privateHostApproved) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provider URL must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provider URL is malformed");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only HTTP/HTTPS provider URLs are supported");
        }
        if ("http".equals(scheme) && !privateHostApproved) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Plain HTTP is only permitted for administrator-approved private hosts");
        }
        if (uri.getUserInfo() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Embedded credentials in URL are prohibited");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provider URL must include a valid host");
        }
        String lowerHost = host.toLowerCase();
        if (METADATA_HOSTS.contains(lowerHost)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cloud metadata endpoints are strictly blocked");
        }

        boolean resolvesPrivate = isPrivateOrRestrictedDestination(lowerHost);
        if (resolvesPrivate && !privateHostApproved) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Private or loopback host requires explicit administrator host approval");
        }
        return uri;
    }

    /**
     * Checks whether the host is a private, loopback, link-local, or site-local address
     * via live DNS resolution to guard against DNS rebinding.
     */
    public boolean isPrivateOrRestrictedDestination(String host) {
        if ("localhost".equalsIgnoreCase(host) || host.endsWith(".local") || host.endsWith(".internal")) {
            return true;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                return true;
            }
            for (InetAddress address : addresses) {
                if (address.isAnyLocalAddress()
                        || address.isLoopbackAddress()
                        || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress()
                        || address.isMulticastAddress()
                        || isCarrierGradeNatOrReserved(address)) {
                    return true;
                }
            }
            return false;
        } catch (UnknownHostException exception) {
            // Unresolvable hosts cannot be verified as safe public endpoints
            return true;
        }
    }

    private static boolean isCarrierGradeNatOrReserved(InetAddress address) {
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            int first = raw[0] & 0xFF;
            int second = raw[1] & 0xFF;
            // 100.64.0.0/10 (CGNAT) or 169.254.0.0/16 (link-local)
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
            if (first == 169 && second == 254) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a hardened RestClient with strict timeouts, TLS verification enabled,
     * and redirects disabled to prevent open-redirect SSRF.
     */
    public RestClient buildSecureRestClient(String baseUrl, boolean privateHostApproved) {
        return buildSecureRestClient(baseUrl, privateHostApproved, null);
    }

    /**
     * Builds a hardened RestClient with optional connection-specific SSLContext (e.g. mTLS),
     * strict timeouts, standard hostname verification, and redirects disabled.
     */
    public RestClient buildSecureRestClient(
            String baseUrl, boolean privateHostApproved, SSLContext sslContext) {
        URI validated = validateDestination(baseUrl, privateHostApproved);
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getHttpConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER);
        if (sslContext != null) {
            builder.sslContext(sslContext);
        }
        HttpClient httpClient = builder.build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getHttpReadTimeoutMs()));
        return RestClient.builder()
                .baseUrl(validated.toString())
                .requestFactory(requestFactory)
                .build();
    }
}
