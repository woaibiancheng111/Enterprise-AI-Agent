package com.shixi.integration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

@Component
@ConfigurationProperties(prefix = "bridge")
public class BridgeSettings {
    public enum Channel { OA, FINANCE, MESSAGE }

    public record Endpoint(URI url, String token) {
        public Endpoint {
            if (url == null || url.getHost() == null || url.getUserInfo() != null || url.getFragment() != null
                    || !("https".equalsIgnoreCase(url.getScheme()) ||
                    ("http".equalsIgnoreCase(url.getScheme()) && Set.of("127.0.0.1", "[::1]").contains(url.getHost())))) {
                throw new IllegalArgumentException("集成地址须使用 HTTPS，本机测试可用回环 HTTP");
            }
            if (token == null || token.isBlank() || token.contains("\n") || token.contains("\r")) {
                throw new IllegalArgumentException("请配置通道专用令牌");
            }
        }

        @Override public String toString() { return "Endpoint[configured]"; }
    }

    private final Map<Channel, Endpoint> endpoints = new EnumMap<>(Channel.class);
    public Map<Channel, Endpoint> getEndpoints() { return endpoints; }
}
