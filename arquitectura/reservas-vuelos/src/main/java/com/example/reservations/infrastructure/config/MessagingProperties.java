package com.example.reservations.infrastructure.config;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
@ConfigurationProperties("reservations.messaging")
public record MessagingProperties(@DefaultValue("false") boolean enabled,@DefaultValue("false") boolean consumerEnabled,
        @DefaultValue("localhost") String host,@DefaultValue("5672") int port,@DefaultValue("/") String vhost,
        @DefaultValue("") String username,@DefaultValue("") String password,@DefaultValue("false") boolean ssl,
        @DefaultValue("3000") int connectionTimeoutMs,@DefaultValue("5000") int confirmTimeoutMs) {
    public MessagingProperties {
        if(port<1||port>65535||connectionTimeoutMs<100||connectionTimeoutMs>10000||confirmTimeoutMs<100||confirmTimeoutMs>10000)
            throw new IllegalArgumentException("Invalid broker budgets");
        if(enabled&&(username.isBlank()||password.isBlank()))throw new IllegalArgumentException("Broker credentials required");
    }
    @Override public String toString(){return "MessagingProperties[redacted]";}
}
