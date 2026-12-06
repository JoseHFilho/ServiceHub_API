package com.servicehub.service;

import com.servicehub.exception.InvalidTransitionException;
import com.servicehub.model.ServiceRequestStatus;

public final class RequestTransitions {
    private RequestTransitions() { }
    public static boolean allowed(ServiceRequestStatus from, ServiceRequestStatus to) {
        if (from == null || to == null) return false;
        return switch (from) {
            case PENDING -> to == ServiceRequestStatus.ACCEPTED || to == ServiceRequestStatus.CANCELLED;
            case ACCEPTED -> to == ServiceRequestStatus.IN_PROGRESS || to == ServiceRequestStatus.CANCELLED;
            case IN_PROGRESS -> to == ServiceRequestStatus.COMPLETED;
            default -> false;
        };
    }
    public static void require(ServiceRequestStatus from, ServiceRequestStatus to) {
        if (to == null) throw new IllegalArgumentException("Informe o estado de destino.");
        if (!allowed(from, to)) {
            throw new InvalidTransitionException("Não é possível mudar de " + from + " para " + to + ".");
        }
    }
}
