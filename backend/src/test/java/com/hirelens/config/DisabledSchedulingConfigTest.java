package com.hirelens.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(properties = "hirelens.orchestration.stale-reaper.scheduling-enabled=false")
class DisabledSchedulingConfigTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void schedulingConfigurationIsNotLoadedWhenDisabled() {
        assertThat(context.getBeansOfType(SchedulingConfig.class)).isEmpty();
    }
}
