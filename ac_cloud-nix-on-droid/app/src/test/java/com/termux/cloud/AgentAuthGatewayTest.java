package com.termux.cloud;

import com.termux.BuildConfig;

import org.junit.Assert;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * #2217 A5 (Termux and Nix-on-Droid, Fable decision (a)): the OPT-IN c3-gateway profile sends x-c3-service with this
 * terminal's declared service, and the default path (the agent-auth env file login-init.sh sources) is byte-identical to
 * what it was before the profile existed. Same file in both terminals.
 */
public class AgentAuthGatewayTest {

    private static final String GW = "http://c3-ml-routing-api.mesh.example:4190";

    /** goose 1.44.0 reads OPENAI_CUSTOM_HEADERS as comma-separated k=v pairs (verified against a local listener). */
    private static Map<String, String> gooseHeaders(String value) {
        Map<String, String> h = new LinkedHashMap<>();
        for (String pair : value.split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) h.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        return h;
    }

    /** The value of `export NAME='v'` in a profile (single-quoted as the profile writes it). */
    private static String exported(String profile, String name) {
        for (String line : profile.split("\n")) {
            String p = "export " + name + "=";
            if (line.startsWith(p)) {
                String v = line.substring(p.length());
                return v.startsWith("'") && v.endsWith("'") ? v.substring(1, v.length() - 1) : v;
            }
        }
        return null;
    }

    @Test
    public void theOptInProfileSendsThisTerminalsServiceHeader() {
        String p = AgentAuth.gatewayProfile(GW + "/", "termux-agents", ".config/cloud-agent-auth/hermes-c3-gateway");
        Assert.assertNotNull(p);
        Assert.assertTrue(p.startsWith(AgentAuth.GATEWAY_MARK + "\n"));
        Assert.assertEquals("openai", exported(p, "GOOSE_PROVIDER"));
        Assert.assertEquals(GW, exported(p, "OPENAI_HOST"));
        Assert.assertEquals("v1/chat/completions", exported(p, "OPENAI_BASE_PATH"));
        Assert.assertEquals("termux-agents", gooseHeaders(exported(p, "OPENAI_CUSTOM_HEADERS")).get("x-c3-service"));
        Assert.assertEquals("\"${HOME:-/root}/.config/cloud-agent-auth/hermes-c3-gateway\"", exported(p, "HERMES_HOME"));
        Assert.assertFalse("the profile carries no OpenRouter key", p.contains("OPENROUTER"));
    }

    @Test
    public void theBuiltProfileNamesTheDeclaredServiceOfThisTerminal() {
        Assert.assertTrue(BuildConfig.CLOUD_C3ML_SERVICE, BuildConfig.CLOUD_C3ML_SERVICE.equals("termux-agents") || BuildConfig.CLOUD_C3ML_SERVICE.equals("nix-agents"));
        Assert.assertTrue("the gateway is declared on the mesh", BuildConfig.CLOUD_C3ML_URL.startsWith("http://") && BuildConfig.CLOUD_C3ML_URL.contains(".mesh."));
        String p = AgentAuth.gatewayProfile(BuildConfig.CLOUD_C3ML_URL, BuildConfig.CLOUD_C3ML_SERVICE, BuildConfig.CLOUD_C3ML_HERMES_HOME);
        Assert.assertEquals(BuildConfig.CLOUD_C3ML_SERVICE, gooseHeaders(exported(p, "OPENAI_CUSTOM_HEADERS")).get("x-c3-service"));
        Assert.assertNotEquals("the opt-in profile is not the file login-init.sh sources", BuildConfig.CLOUD_AGENT_AUTH_ENV, BuildConfig.CLOUD_C3ML_PROFILE);
    }

    @Test
    public void theHermesConfigIsTheGatewayWithTheServiceHeader() {
        String y = AgentAuth.hermesConfig(GW, "nix-agents");
        Assert.assertNotNull(y);
        Assert.assertTrue(y.startsWith(AgentAuth.GATEWAY_MARK + "\n"));
        Assert.assertTrue(y.contains("model:\n  provider: custom:c3-gateway\n"));
        Assert.assertTrue(y.contains("    api: \"" + GW + "/v1\"\n"));
        Assert.assertTrue(y.contains("    extra_headers:\n      x-c3-service: \"nix-agents\"\n"));
    }

    @Test
    public void noGatewayOrNoServiceDeclaredWritesNoProfile() {
        Assert.assertNull(AgentAuth.gatewayProfile("", "termux-agents", "h"));
        Assert.assertNull(AgentAuth.gatewayProfile("  ", "termux-agents", "h"));
        Assert.assertNull(AgentAuth.gatewayProfile(GW, "", "h"));
        Assert.assertNull(AgentAuth.hermesConfig("", "nix-agents"));
        Assert.assertNull(AgentAuth.hermesConfig(GW, " "));
    }

    @Test
    public void theDefaultPathIsByteIdenticalToToday() {
        Map<String, Object> store = new TreeMap<>();
        store.put("OPENROUTER_API_KEY", "sk-or-test");
        store.put("CLAUDE_CODE_OAUTH_TOKEN", "it's");
        store.put("not a name", "x");
        store.put("EMPTY", "  ");
        store.put("NUMBER", 7);
        // The exact text AgentAuth.render wrote before #2217: nothing of the gateway profile reaches the sourced file.
        String before = "# #790 written by this terminal from its agent-auth store (Configs > Account). Do not edit.\n"
            + "export CLAUDE_CODE_OAUTH_TOKEN='it'\\''s'\n"
            + "export OPENROUTER_API_KEY='sk-or-test'\n";
        Assert.assertEquals(before, AgentAuth.render(store));
        Assert.assertNull(AgentAuth.render(new TreeMap<String, Object>()));
    }
}
