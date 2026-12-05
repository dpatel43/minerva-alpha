package com.minerva.alpha;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

@TestPropertySource(properties = {
        "minerva-alpha.rate-limit.auth.limit=3",
        "minerva-alpha.rate-limit.auth.window=1m"
})
class AuthRateLimitIT extends IntegrationTest {

    @Test
    void tooManyAuthRequestsFromOneIpGet429() throws Exception {
        for (int i = 0; i < 3; i++) {
            attemptFrom("10.1.1.1").andExpect(status().isUnauthorized());
        }

        attemptFrom("10.1.1.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429));

        // Other clients are unaffected.
        attemptFrom("10.2.2.2").andExpect(status().isUnauthorized());
    }

    private ResultActions attemptFrom(String ip) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"bogus\"}")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                }));
    }
}
