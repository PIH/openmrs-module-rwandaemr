package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.nio.charset.StandardCharsets;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.codehaus.jackson.JsonNode;
import org.codehaus.jackson.map.ObjectMapper;
import org.codehaus.jackson.node.ObjectNode;
import org.openmrs.module.rwandaemr.integration.HttpUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Talks to the MoH Cancer Registry: logs in to get a JWT and posts screening visit Bundles.
 */
@Component
public class CancerRegistryClient {

    protected final Log log = LogFactory.getLog(getClass());

    private static final String[] TOKEN_FIELDS = { "accessToken", "token", "access_token", "jwt", "idToken" };

    private final CancerRegistryConfig config;
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile String token;

    public CancerRegistryClient(@Autowired CancerRegistryConfig config) {
        this.config = config;
    }

    /**
     * Posts the Bundle to /api/v1/screening/visits. Logs in again once if the token was refused.
     *
     * @return the response body
     * @throws IllegalStateException if the registry does not accept the Bundle
     */
    public String postScreeningVisit(String bundleJson) throws Exception {
        try (CloseableHttpClient httpClient = HttpUtils.getHttpClient(null, null, true)) {
            Response response = post(httpClient, bundleJson, getToken(httpClient, false));
            if (response.status == 401 || response.status == 403) {
                response = post(httpClient, bundleJson, getToken(httpClient, true));
            }
            if (response.status != 200 && response.status != 201) {
                throw new IllegalStateException("Cancer registry responded with " + response.status + ": "
                        + StringUtils.abbreviate(StringUtils.defaultString(response.body), 1000));
            }
            return response.body;
        }
    }

    private Response post(CloseableHttpClient httpClient, String bundleJson, String jwt) throws Exception {
        HttpPost post = new HttpPost(config.getEndpointUrl(CancerRegistryConfig.SCREENING_VISITS_PATH));
        post.setHeader("Accept", "application/json");
        post.setHeader("Authorization", "Bearer " + jwt);
        post.setEntity(new StringEntity(bundleJson, ContentType.APPLICATION_JSON));
        try (CloseableHttpResponse response = httpClient.execute(post)) {
            String body = response.getEntity() == null ? null : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            return new Response(response.getStatusLine().getStatusCode(), body);
        }
    }

    private synchronized String getToken(CloseableHttpClient httpClient, boolean renew) throws Exception {
        if (token != null && !renew) {
            return token;
        }
        token = null;
        ObjectNode credentials = mapper.createObjectNode();
        credentials.put("username", config.getUsername());
        credentials.put("password", config.getPassword());

        HttpPost login = new HttpPost(config.getEndpointUrl(CancerRegistryConfig.LOGIN_PATH));
        login.setHeader("Accept", "application/json");
        login.setEntity(new StringEntity(mapper.writeValueAsString(credentials), ContentType.APPLICATION_JSON));
        try (CloseableHttpResponse response = httpClient.execute(login)) {
            int status = response.getStatusLine().getStatusCode();
            String body = response.getEntity() == null ? null : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            if (status != 200 && status != 201) {
                // The body is not logged: it may echo the account name.
                throw new IllegalStateException("Cancer registry login failed with status " + status);
            }
            String found = findToken(body == null ? null : mapper.readTree(body));
            if (found == null) {
                throw new IllegalStateException("Cancer registry login response has no token (expected one of "
                        + StringUtils.join(TOKEN_FIELDS, ", ") + ")");
            }
            token = found;
            return token;
        }
    }

    /**
     * The login response is only documented as an object, so the token is looked for under the usual
     * names, at the top level or inside "data".
     */
    static String findToken(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isTextual() && StringUtils.isNotBlank(node.getTextValue())) {
            return node.getTextValue();
        }
        for (String field : TOKEN_FIELDS) {
            JsonNode value = node.get(field);
            if (value != null && value.isTextual() && StringUtils.isNotBlank(value.getTextValue())) {
                return value.getTextValue();
            }
        }
        JsonNode data = node.get("data");
        return data != null && data.isObject() ? findToken(data) : null;
    }

    private static class Response {

        private final int status;
        private final String body;

        private Response(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
