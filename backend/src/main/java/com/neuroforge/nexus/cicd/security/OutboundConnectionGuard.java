package com.neuroforge.nexus.cicd.security;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.util.Timeout;
import java.time.Duration;
import java.util.Set;
import javax.net.ssl.SSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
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
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid provider authority, query or fragment");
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
                if ((address.getAddress().length == 16 && (address.getAddress()[0] & 0xfe) == 0xfc)
                        || address.isAnyLocalAddress()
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
        return pinnedClient(validated, privateHostApproved, sslContext, null);
    }

    public String destinationIdentity(URI uri) {
        return identity(uri, resolve(uri, true));
    }

    private static String identity(URI uri, InetAddress[] addresses) {
        return uri.toASCIIString() + "|" + Arrays.stream(addresses).map(InetAddress::getHostAddress)
                .sorted().distinct().toList();
    }

    private InetAddress[] resolve(URI uri, boolean allowPrivate) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
            for (InetAddress address : addresses) {
                byte[] bytes = address.getAddress();
                boolean local = address.isSiteLocalAddress() || address.isLoopbackAddress()
                        || (bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc);
                if (address.isAnyLocalAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()
                        || isCarrierGradeNatOrReserved(address) || address.getHostAddress().equals("168.63.129.16")
                        || (bytes.length == 4 && bytes[0] == 0)
                        || (bytes.length == 16 && !local && (bytes[0] & 0xe0) != 0x20)
                        || (local && !allowPrivate) || (!local && uri.getScheme().equalsIgnoreCase("http"))) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Destination address is prohibited");
                }
            }
            return addresses;
        } catch (UnknownHostException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Destination cannot be resolved");
        }
    }

    public RestClient pinnedClient(URI base, boolean privateApproved, SSLContext context, String approvedIdentity) {
        URI uri = validateDestination(base.toString(), privateApproved);
        InetAddress[] addresses = resolve(uri, privateApproved);
        if (approvedIdentity != null && !approvedIdentity.equals(identity(uri, addresses))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Destination changed. New approval required");
        }
        // Connect only to the checked addresses. Preserve the original host for SNI and hostname checks.
        var manager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofMilliseconds(properties.getHttpConnectTimeoutMs()))
                        .setSocketTimeout(Timeout.ofMilliseconds(properties.getHttpReadTimeoutMs())).build())
                .setDnsResolver(new DnsResolver() {
                    public InetAddress[] resolve(String host) throws UnknownHostException {
                        if (!uri.getHost().replace("[", "").replace("]", "").equalsIgnoreCase(host)) {
                            throw new UnknownHostException("Unexpected destination");
                        }
                        return addresses.clone();
                    }
                    public String resolveCanonicalHostname(String host) { return host; }
                });
        if (context != null) {
            manager.setTlsSocketStrategy(ClientTlsStrategyBuilder.create().setSslContext(context).buildClassic());
        }
        var client = HttpClients.custom().setConnectionManager(manager.build()).disableRedirectHandling()
                .disableAutomaticRetries().disableCookieManagement().disableContentCompression()
                .setConnectionReuseStrategy((request, response, ctx) -> false).build();
        var factory = new HttpComponentsClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofMillis(properties.getHttpReadTimeoutMs()));
        return RestClient.builder().baseUrl(uri.toString()).requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    URI target = request.getURI();
                    if (!uri.getScheme().equalsIgnoreCase(target.getScheme())
                            || !uri.getRawAuthority().equalsIgnoreCase(target.getRawAuthority())) {
                        throw new java.io.IOException("Provider origin changed");
                    }
                    return execution.execute(request, body);
                }).build();
    }
}
