package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.io.File;
import java.io.InputStream;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.codehaus.jackson.map.DeserializationConfig;
import org.codehaus.jackson.map.ObjectMapper;
import org.openmrs.util.ConfigUtil;
import org.openmrs.util.OpenmrsUtil;
import org.springframework.stereotype.Component;

/**
 * Settings of the MoH Cancer Registry connection. All values are global properties (or runtime
 * properties) so they can be changed without a rebuild.
 */
@Component
public class CancerRegistryConfig {

    protected final Log log = LogFactory.getLog(getClass());

    /** "true" turns on queueing and pushing of screening visits */
    public static final String ENABLED_PROPERTY = "rwandaemr.cancerRegistry.enabled";

    /** Base url of the registry, e.g. http://197.243.24.138:5001/cancer-registry */
    public static final String URL_PROPERTY = "rwandaemr.cancerRegistry.url";

    /** Account (email) used to get a JWT from /api/v1/auth/login */
    public static final String USERNAME_PROPERTY = "rwandaemr.cancerRegistry.username";

    public static final String PASSWORD_PROPERTY = "rwandaemr.cancerRegistry.password";

    /** Optional path of a mapping file that replaces the one shipped with the module */
    public static final String MAPPING_FILE_PROPERTY = "rwandaemr.cancerRegistry.mappingFile";

    public static final String SCREENING_VISITS_PATH = "/api/v1/screening/visits";

    public static final String LOGIN_PATH = "/api/v1/auth/login";

    static final String MAPPING_RESOURCE = "/cancerregistry/cervical-screening-mapping.json";

    static final String MAPPING_CONFIGURATION_FILE = "configuration" + File.separator + "cancerregistry"
            + File.separator + "cervical-screening-mapping.json";

    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationConfig.Feature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public boolean isEnabled() {
        String enabled = getProperty(ENABLED_PROPERTY);
        return "true".equalsIgnoreCase(StringUtils.trimToEmpty(enabled))
                && StringUtils.isNotBlank(getBaseUrl())
                && StringUtils.isNotBlank(getUsername())
                && StringUtils.isNotBlank(getPassword());
    }

    /**
     * @return the base url without a trailing slash, or null
     */
    public String getBaseUrl() {
        String url = StringUtils.trimToNull(getProperty(URL_PROPERTY));
        while (url != null && url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    public String getEndpointUrl(String path) {
        String base = getBaseUrl();
        return base == null ? null : base + path;
    }

    public String getUsername() {
        return getProperty(USERNAME_PROPERTY);
    }

    public String getPassword() {
        return getProperty(PASSWORD_PROPERTY);
    }

    /**
     * Loads the mapping from, in order: the file named by {@link #MAPPING_FILE_PROPERTY},
     * &lt;application data&gt;/configuration/cancerregistry/cervical-screening-mapping.json, and the copy
     * shipped in this module. It is read every time so that edits apply without a restart.
     */
    public CancerScreeningMapping getMapping() {
        try {
            File file = getMappingFile();
            if (file != null) {
                return mapper.readValue(file, CancerScreeningMapping.class);
            }
            try (InputStream in = getClass().getResourceAsStream(MAPPING_RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("Cancer registry mapping not found: " + MAPPING_RESOURCE);
                }
                return mapper.readValue(in, CancerScreeningMapping.class);
            }
        }
        catch (IllegalStateException e) {
            throw e;
        }
        catch (Exception e) {
            throw new IllegalStateException("Unable to read the cancer registry mapping", e);
        }
    }

    protected File getMappingFile() {
        String configured = StringUtils.trimToNull(getProperty(MAPPING_FILE_PROPERTY));
        if (configured != null) {
            File file = new File(configured);
            if (file.isFile()) {
                return file;
            }
            log.warn(MAPPING_FILE_PROPERTY + " points to a missing file: " + configured + ", using the default mapping");
        }
        File inConfiguration = new File(OpenmrsUtil.getApplicationDataDirectory(), MAPPING_CONFIGURATION_FILE);
        return inConfiguration.isFile() ? inConfiguration : null;
    }

    protected String getProperty(String name) {
        try {
            return ConfigUtil.getProperty(name);
        }
        catch (Exception e) {
            return null;
        }
    }
}
