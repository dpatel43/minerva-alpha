package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** Settings of the profile the public deployment runs with. */
class KubeProfileTest {

    @Test
    void apiDocsAndSwaggerUiAreOffOnThePublicApi() throws IOException {
        PropertySource<?> kube = new YamlPropertySourceLoader()
                .load("kube", new ClassPathResource("application-kube.yml"))
                .getFirst();

        assertThat(kube.getProperty("springdoc.api-docs.enabled")).isEqualTo(false);
        assertThat(kube.getProperty("springdoc.swagger-ui.enabled")).isEqualTo(false);
    }
}
