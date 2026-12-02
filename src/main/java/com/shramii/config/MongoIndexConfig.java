package com.shramii.config;

import com.shramii.entity.LocationPing;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.time.Duration;

@Slf4j
@Configuration
@ConditionalOnBean(MongoTemplate.class)
@EnableConfigurationProperties(TrackingProperties.class)
public class MongoIndexConfig {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    @Bean
    public ApplicationRunner ensureLocationPingIndexes(
            MongoTemplate mongoTemplate,
            TrackingProperties trackingProperties
    ) {
        return args -> {
            IndexOperations indexOps = mongoTemplate.indexOps(LocationPing.class);
            indexOps.createIndex(new Index()
                    .on("orderId", Sort.Direction.ASC)
                    .on("recordedAt", Sort.Direction.DESC)
                    .named("idx_order_recorded_at"));

            Duration ttl = trackingProperties.pingTtl() != null ? trackingProperties.pingTtl() : DEFAULT_TTL;
            indexOps.createIndex(new Index()
                    .on("recordedAt", Sort.Direction.ASC)
                    .expire(ttl)
                    .named("idx_recorded_at_ttl"));

            log.info("Ensured MongoDB indexes on location_pings with TTL={}", ttl);
        };
    }
}
