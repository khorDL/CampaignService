package com.example.campaign.provider;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.example.campaign.campaign.Channel;
import com.example.campaign.shared.TokenBucket;

@Configuration
@EnableConfigurationProperties(ProviderProperties.class)
public class ProviderConfig {

    @Bean
    ProviderSimulator providerSimulator(ProviderProperties props, ProviderMessageStore store, Clock clock) {
        Map<Channel, TokenBucket> buckets = new EnumMap<>(Channel.class);
        for (Channel c : Channel.values()) {
            buckets.put(c, TokenBucket.perMinute(props.rateLimitPerMinute()));
        }
        return new ProviderSimulator(props, store, new Random(), d -> Thread.sleep(d), clock, buckets);
    }
}
