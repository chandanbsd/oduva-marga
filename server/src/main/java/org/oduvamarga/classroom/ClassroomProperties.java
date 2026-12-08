package org.oduvamarga.classroom;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("classroom")
record ClassroomProperties(URI publicUrl, URI identityUrl, String oidcSecret, String provisioningSecret) {
    String issuer() {
        return publicUrl + "/auth/realms/oduvamarga";
    }

    String identityRealm() {
        return identityUrl + "/realms/oduvamarga";
    }
}
