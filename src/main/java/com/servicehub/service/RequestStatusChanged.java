package com.servicehub.service;

import com.servicehub.model.ServiceRequestStatus;

public record RequestStatusChanged(ServiceRequestStatus status) { }
