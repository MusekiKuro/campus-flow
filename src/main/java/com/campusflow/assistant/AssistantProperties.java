package com.campusflow.assistant;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campusflow.assistant")
public class AssistantProperties {
    private boolean enabled;
    private String apiKey = "";
    private String model = "mercury-2.5";
    private URI endpoint = URI.create("https://api.inceptionlabs.ai/v1/chat/completions");
    private String openrouterApiKey = "";
    private String openrouterModel = "openrouter/free";
    private URI openrouterEndpoint = URI.create("https://openrouter.ai/api/v1/chat/completions");
    private boolean allowLoopbackHttp;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? "" : apiKey; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public URI getEndpoint() { return endpoint; }
    public void setEndpoint(URI endpoint) { this.endpoint = endpoint; }
    public String getOpenrouterApiKey() { return openrouterApiKey; }
    public void setOpenrouterApiKey(String openrouterApiKey) { this.openrouterApiKey = openrouterApiKey == null ? "" : openrouterApiKey; }
    public String getOpenrouterModel() { return openrouterModel; }
    public void setOpenrouterModel(String openrouterModel) { this.openrouterModel = openrouterModel; }
    public URI getOpenrouterEndpoint() { return openrouterEndpoint; }
    public void setOpenrouterEndpoint(URI openrouterEndpoint) { this.openrouterEndpoint = openrouterEndpoint; }
    public boolean isAllowLoopbackHttp() { return allowLoopbackHttp; }
    public void setAllowLoopbackHttp(boolean allowLoopbackHttp) { this.allowLoopbackHttp = allowLoopbackHttp; }
    public boolean hasInceptionKey() { return !apiKey.isBlank(); }
    public boolean hasOpenrouterKey() { return !openrouterApiKey.isBlank(); }
    public boolean inceptionConfigured() { return enabled && hasInceptionKey(); }
    public boolean openrouterConfigured() { return enabled && hasOpenrouterKey(); }
    public boolean configured() { return inceptionConfigured() || openrouterConfigured(); }
}
