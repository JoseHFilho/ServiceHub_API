package com.servicehub.service;

import com.servicehub.exception.*;
import com.servicehub.model.*;
import com.servicehub.model.dto.*;
import com.servicehub.repository.*;
import com.servicehub.security.AccessPolicy;
import com.servicehub.validation.InputNormalizer;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ServiceRequestService {
    private final ServiceRequestRepository repository;
    private final ServiceOfferingRepository offerings;
    private final AccessPolicy access;
    private final BusinessLocks locks;
    private final ApplicationEventPublisher events;

    public ServiceRequestService(ServiceRequestRepository repository, AccessPolicy access,
            BusinessLocks locks, ServiceOfferingRepository offerings, ApplicationEventPublisher events) {
        this.repository = repository; this.access = access; this.locks = locks; this.offerings = offerings;
        this.events = events;
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'CLIENT')")
    public RequestResponse create(RequestCreateDTO dto, Long clientId) {
        return RequestResponse.from(createRequest(dto, access.actingFor("CLIENT", clientId), true));
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'PROVIDER')")
    public RequestResponse createForCurrentCustomer(RequestCreateDTO dto) {
        return RequestResponse.from(createRequest(dto, access.currentUserId(), false));
    }

    private ServiceRequest createRequest(RequestCreateDTO dto, Long clientId, boolean legacy) {
        access.requireUser(clientId);
        locks.validate(dto);
        Long providerId = offerings.findProviderIdById(dto.serviceId())
                .orElseThrow(() -> new ResourceNotFoundException("Serviço indisponível."));
        if (clientId.equals(providerId)) throw new BusinessConflictException("Não é permitido contratar o próprio serviço.");
        var users = locks.users(access.currentUserId(), clientId, providerId);
        var client = users.get(clientId);
        var offering = locks.service(dto.serviceId());
        if (!client.isActive() || (legacy && client.getRole() != UserRole.CLIENT)) {
            throw new ResourceNotFoundException("Cliente indisponível.");
        }
        if (!offering.isActive() || !users.get(providerId).isActive() || users.get(providerId).getRole() != UserRole.PROVIDER) {
            if (legacy) throw new ResourceNotFoundException("Serviço indisponível.");
            throw new BusinessConflictException("Serviço inativo ou indisponível para contratação.");
        }
        var request = new ServiceRequest();
        request.setClient(client); request.setService(offering);
        request.setTotalPrice(offering.getPrice()); request.setStatus(ServiceRequestStatus.PENDING);
        request.setScheduledAt(dto.scheduledAt()); request.setNotes(InputNormalizer.escapeHtml(dto.notes()));
        return repository.save(request);
    }

    @PreAuthorize("isAuthenticated()")
    public RequestResponse changeStatus(Long id, RequestStatusDTO dto) {
        locks.validate(dto);
        var request = editable(id);
        transition(request, dto.status());
        return RequestResponse.from(repository.saveAndFlush(request));
    }

    private void transition(ServiceRequest request, ServiceRequestStatus target) {
        RequestTransitions.require(request.getStatus(), target);
        Long providerId = request.getService().getProvider().getId();
        if (!access.isAdmin() && !providerId.equals(access.currentUserId())) {
            if (target != ServiceRequestStatus.CANCELLED) throw new AccessDeniedException("Acesso negado.");
        } else if (!access.isAdmin()) access.requireProvider(providerId);
        request.setStatus(target);
        events.publishEvent(new RequestStatusChanged(target));
    }

    /** Compatibility API cannot reassign participants, price, or bypass status transitions. */
    @PreAuthorize("isAuthenticated()")
    public ServiceRequest save(ServiceRequest input) {
        if (input == null || input.getClient() == null || input.getService() == null
                || input.getClient().getId() == null || input.getService().getId() == null) {
            throw new IllegalArgumentException("Cliente e serviço são obrigatórios.");
        }
        Long id = input.getId(), clientId = input.getClient().getId(), serviceId = input.getService().getId();
        var price = input.getTotalPrice();
        var target = input.getStatus();
        var dto = new RequestCreateDTO(serviceId, input.getScheduledAt(), input.getNotes());
        locks.detachInput(input);
        if (id == null) {
            if (target != ServiceRequestStatus.PENDING) throw new BusinessConflictException("Uma solicitação inicia em PENDING.");
            if (!access.isAdmin() && !access.hasRole("CLIENT")) throw new AccessDeniedException("Acesso negado.");
            return createRequest(dto, clientId, true);
        }
        var request = editable(id);
        if (!request.getClient().getId().equals(clientId) || !request.getService().getId().equals(serviceId)
                || price == null || request.getTotalPrice().compareTo(price) != 0) {
            throw new AccessDeniedException("Os participantes e o preço histórico não podem ser substituídos.");
        }
        if (request.getStatus() != target) transition(request, target);
        return repository.save(request);
    }

    private ServiceRequest editable(Long id) {
        var route = repository.findParticipantsById(id).orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado: " + id));
        access.requireParticipant(route.getClientId(), route.getProviderId());
        locks.users(access.currentUserId(), route.getClientId(), route.getProviderId());
        locks.service(route.getServiceId());
        return locks.request(id);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ServiceRequest findById(Long id) {
        var request = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado: " + id));
        access.requireParticipant(request.getClient().getId(), request.getService().getProvider().getId());
        return request;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public RequestResponse get(Long id) { return RequestResponse.from(findById(id)); }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public PageResponse<RequestResponse> list(ServiceRequestStatus status, Long serviceId, Pageable page) {
        return list(status, serviceId, null, page);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public PageResponse<RequestResponse> listForCurrentUser(ServiceRequestStatus status, String role, Pageable page) {
        return list(status, null, role, page);
    }

    private PageResponse<RequestResponse> list(ServiceRequestStatus status, Long serviceId, String role, Pageable page) {
        Specification<ServiceRequest> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            if (!access.isAdmin()) {
                Long userId = access.currentUserId();
                var asCustomer = cb.equal(root.get("client").get("id"), userId);
                var asProvider = cb.equal(root.get("service").get("provider").get("id"), userId);
                predicates.add(switch (role == null ? "" : role) {
                    case "client" -> asCustomer;
                    case "provider" -> asProvider;
                    default -> cb.or(asCustomer, asProvider);
                });
            }
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (serviceId != null) predicates.add(cb.equal(root.get("service").get("id"), serviceId));
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return PageResponse.from(repository.findAll(spec, page).map(RequestResponse::from));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public List<ServiceRequest> findAll() { access.requireAdmin(); return repository.findAll(); }

    @PreAuthorize("hasRole('ADMIN')")
    public void delete(Long id) {
        access.requireAdmin();
        var request = editable(id);
        if (ServiceRequestStatus.openStatuses().contains(request.getStatus())) throw new BusinessConflictException("Solicitação em andamento.");
        repository.delete(request);
    }
}
