package com.olimpiici.arena.config;

import java.time.Duration;

import org.ehcache.config.builders.CacheConfigurationBuilder;
import org.ehcache.config.builders.ExpiryPolicyBuilder;
import org.ehcache.config.builders.ResourcePoolsBuilder;
import org.ehcache.jsr107.Eh107Configuration;
import org.springframework.boot.autoconfigure.cache.JCacheManagerCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.jhipster.config.JHipsterProperties;
import io.github.jhipster.config.jcache.BeanClassLoaderAwareJCacheRegionFactory;

@Configuration
@EnableCaching
public class CacheConfiguration {

    private static final long STANDINGS_CACHE_TTL_SECONDS = 300;
    private static final long STANDINGS_CACHE_MAX_ENTRIES = 500;

    private final javax.cache.configuration.Configuration<Object, Object> jcacheConfiguration;
    private final javax.cache.configuration.Configuration<Object, Object> standingsCacheConfiguration;

    public CacheConfiguration(JHipsterProperties jHipsterProperties) {
        BeanClassLoaderAwareJCacheRegionFactory.setBeanClassLoader(this.getClass().getClassLoader());
        JHipsterProperties.Cache.Ehcache ehcache =
            jHipsterProperties.getCache().getEhcache();

        jcacheConfiguration = Eh107Configuration.fromEhcacheCacheConfiguration(
            CacheConfigurationBuilder.newCacheConfigurationBuilder(Object.class, Object.class,
                ResourcePoolsBuilder.heap(ehcache.getMaxEntries()))
                .withExpiry(ExpiryPolicyBuilder.timeToLiveExpiration(Duration.ofSeconds(ehcache.getTimeToLiveSeconds())))
                .build());

        standingsCacheConfiguration = Eh107Configuration.fromEhcacheCacheConfiguration(
            CacheConfigurationBuilder.newCacheConfigurationBuilder(Object.class, Object.class,
                ResourcePoolsBuilder.heap(STANDINGS_CACHE_MAX_ENTRIES))
                .withExpiry(ExpiryPolicyBuilder.timeToLiveExpiration(Duration.ofSeconds(STANDINGS_CACHE_TTL_SECONDS)))
                .build());
    }

    @Bean
    public JCacheManagerCustomizer cacheManagerCustomizer() {
        return cm -> {
            cm.createCache(com.olimpiici.arena.repository.UserRepository.USERS_BY_LOGIN_CACHE, jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.repository.UserRepository.USERS_BY_EMAIL_CACHE, jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.service.CompetitionService.COMPETITION_SUBTREE_PROBLEMS_CACHE, jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.service.CompetitionService.COMPETITION_TREE_STRUCTURE_CACHE, jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.service.CompetitionService.STANDINGS_CACHE, standingsCacheConfiguration);
            cm.createCache(com.olimpiici.arena.service.CompetitionService.USER_COMPETITION_POINTS_CACHE, standingsCacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.User.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Authority.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.User.class.getName() + ".authorities", jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Competition.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Problem.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.CompetitionProblem.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Submission.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.TagCollection.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Tag.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.TagCollectionTag.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Topic.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.Comment.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.TopicSubscriptions.class.getName(), jcacheConfiguration);
            cm.createCache(com.olimpiici.arena.domain.ProblemTopic.class.getName(), jcacheConfiguration);
            // jhipster-needle-ehcache-add-entry
        };
    }
}
