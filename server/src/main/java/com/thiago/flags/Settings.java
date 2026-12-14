package com.thiago.flags;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("flags")
public record Settings(String adminToken, boolean publicDemo, Map<String, String> sdkKeys) {
}
