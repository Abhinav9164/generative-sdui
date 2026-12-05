package dev.sdui;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches JSON from a user-supplied API. The server makes the request, so it must not be usable to
 * reach this machine or its network: https only, public addresses only, no redirects, bounded size.
 * Known gap: the address is checked and then resolved again by the HTTP client (DNS rebinding).
 */
@Component
public class DataFetcher {
    private static final int MAX_BYTES = 200 * 1024;
    private static final int MAX_REMEMBERED = 100;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final Map<String, JsonNode> lastGood = new ConcurrentHashMap<>();
    private final JsonMapper mapper;

    public DataFetcher(JsonMapper mapper) {
        this.mapper = mapper;
    }

    public JsonNode fetch(String url) {
        URI uri = checked(url);
        try {
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json").GET().build();
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    throw new GenerationException("The API answered " + response.statusCode());
                }
                byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new GenerationException("The API response is over 200 KB");
                JsonNode json = mapper.readTree(bytes);
                if (!json.isObject() && !json.isArray()) throw new GenerationException("The API did not return JSON");
                if (lastGood.size() >= MAX_REMEMBERED) lastGood.clear();
                lastGood.put(url, json);
                return json;
            }
        } catch (JacksonException e) {
            throw new GenerationException("The API did not return JSON");
        } catch (IOException e) {
            throw new GenerationException("Could not reach the API");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GenerationException("The API request was interrupted");
        }
    }

    /** Like fetch, but if the API is failing, returns the last response that worked. */
    public JsonNode fetchOrLastGood(String url) {
        try {
            return fetch(url);
        } catch (GenerationException e) {
            JsonNode previous = lastGood.get(url);
            if (previous == null) throw e;
            return previous;
        }
    }

    static URI checked(String url) {
        try {
            URI uri = URI.create(url == null ? "" : url.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || url.length() > 1000) {
                throw new GenerationException("Use a public https:// API address");
            }
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (!isPublic(address)) throw new GenerationException("That address is not public");
            }
            return uri;
        } catch (IllegalArgumentException e) {
            throw new GenerationException("That is not a valid address");
        } catch (java.net.UnknownHostException e) {
            throw new GenerationException("Unknown host");
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        int first = b[0] & 0xff;
        if (a instanceof Inet4Address) {
            boolean carrierNat = first == 100 && (b[1] & 0xc0) == 64;
            return first != 0 && first < 224 && !carrierNat;
        }
        return (first & 0xfe) != 0xfc; // IPv6 unique local
    }

    /** A compact list of bindable paths with example values, for the agents. */
    public static String describe(JsonNode data) {
        StringBuilder out = new StringBuilder();
        describe(data, "data", 0, out);
        return out.length() > 3000 ? out.substring(0, 3000) : out.toString();
    }

    private static void describe(JsonNode node, String path, int depth, StringBuilder out) {
        if (out.length() > 3000 || depth > 4) return;
        if (node.isArray()) {
            out.append(path).append(" : list of ").append(node.size()).append(" (use as repeat)\n");
            if (!node.isEmpty()) describe(node.get(0), "item", depth + 1, out);
        } else if (node.isObject()) {
            node.properties().forEach(e -> describe(e.getValue(), path + "." + e.getKey(), depth + 1, out));
        } else {
            String example = node.asString("");
            out.append(path).append(" = ").append(example, 0, Math.min(60, example.length())).append('\n');
        }
    }
}
