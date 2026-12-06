package com.servicehub.observability;

import com.servicehub.model.ServiceRequestStatus;
import com.servicehub.service.RequestStatusChanged;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class RequestTransitionMetrics {
    private final Map<ServiceRequestStatus, Counter> counters = new EnumMap<>(ServiceRequestStatus.class);

    public RequestTransitionMetrics(MeterRegistry registry) {
        for (ServiceRequestStatus status : ServiceRequestStatus.values()) {
            if (status == ServiceRequestStatus.PENDING) continue;
            counters.put(status, Counter.builder("servicehub.requests.transitions")
                    .description("Mudanças de estado confirmadas no banco")
                    .tag("status", status.name()).register(registry));
        }
    }

    @TransactionalEventListener
    public void count(RequestStatusChanged event) {
        counters.get(event.status()).increment();
    }
}
