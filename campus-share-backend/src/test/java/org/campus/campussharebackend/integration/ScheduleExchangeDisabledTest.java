package org.campus.campussharebackend.integration;

import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.integration.controller.ScheduleExchangeController;
import org.campus.campussharebackend.integration.service.ScheduleExchangeService;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ScheduleExchangeDisabledTest {
    @Test
    void missingConfigurationCannotEnableExchangeUsingPublicDemoKey() {
        var service = mock(ScheduleExchangeService.class);
        for (String key : java.util.List.of("", " ")) {
            var controller = new ScheduleExchangeController(service, key);
            assertThatThrownBy(() -> controller.exchange("demo-integration-key", null))
                    .isInstanceOfSatisfying(BusinessException.class, exception -> {
                        assertThat(exception.status()).isEqualTo(503);
                        assertThat(exception.code()).isEqualTo("INTEGRATION_DISABLED");
                    });
        }
        verifyNoInteractions(service);
    }
}
