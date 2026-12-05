package com.minerva.alpha;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.api.security.RequiresPlan;
import com.minerva.alpha.common.plan.PlanTier;

@Import(RequiresPlanIT.PlanGatedEndpoints.class)
class RequiresPlanIT extends IntegrationTest {

    @Test
    void freeUserCannotUseProFeature() throws Exception {
        mvc.perform(get("/test/pro").with(jwt().jwt(j -> j.claim("plan", "FREE"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void proAndPremiumUsersCanUseProFeature() throws Exception {
        mvc.perform(get("/test/pro").with(jwt().jwt(j -> j.claim("plan", "PRO"))))
                .andExpect(status().isOk());
        mvc.perform(get("/test/pro").with(jwt().jwt(j -> j.claim("plan", "PREMIUM"))))
                .andExpect(status().isOk());
    }

    @Test
    void proUserCannotUsePremiumFeature() throws Exception {
        mvc.perform(get("/test/premium").with(jwt().jwt(j -> j.claim("plan", "PRO"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokenWithoutPlanIsDenied() throws Exception {
        mvc.perform(get("/test/pro").with(jwt())).andExpect(status().isForbidden());
    }

    @Test
    void realFreeUserTokenIsDeniedProFeature() throws Exception {
        String accessToken = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");
        getWithToken("/test/pro", accessToken).andExpect(status().isForbidden());
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(PlanGatedController.class)
    static class PlanGatedEndpoints {
    }

    @RestController
    static class PlanGatedController {

        @GetMapping("/test/pro")
        @RequiresPlan(PlanTier.PRO)
        String pro() {
            return "pro";
        }

        @GetMapping("/test/premium")
        @RequiresPlan(PlanTier.PREMIUM)
        String premium() {
            return "premium";
        }
    }
}
