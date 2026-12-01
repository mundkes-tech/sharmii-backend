package com.shramii.config;

import com.stripe.Stripe;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(StripeProperties.class)
@RequiredArgsConstructor
public class StripeConfig {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    private final StripeProperties stripeProperties;

    @PostConstruct
    void initStripe() {
        Stripe.apiKey = stripeProperties.secretKey();
        Stripe.setConnectTimeout(CONNECT_TIMEOUT_MS);
        Stripe.setReadTimeout(READ_TIMEOUT_MS);
    }
}
