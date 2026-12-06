package com.servicehub.service;

import com.servicehub.exception.*;
import com.servicehub.model.*;
import com.servicehub.model.dto.*;
import com.servicehub.repository.*;
import com.servicehub.security.AccessPolicy;
import com.servicehub.validation.InputNormalizer;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ServiceOfferingService {
    private final ServiceOfferingRepository repository;
    private final ServiceRequestRepository requests;
    private final AccessPolicy access;
    private final BusinessLocks locks;

    public ServiceOfferingService(ServiceOfferingRepository repository, ServiceRequestRepository requests,
            AccessPolicy access, BusinessLocks locks) {
        this.repository = repository; this.requests = requests; this.access = access; this.locks = locks;
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public ServiceResponse create(ServiceWriteDTO dto, Long providerId) {
        return ServiceResponse.from(createOffering(dto, access.actingFor("PROVIDER", providerId)));
    }

    @PreAuthorize("hasRole('PROVIDER')")
    public ServiceResponse createForCurrentProvider(ServiceWriteDTO dto) {
        return ServiceResponse.from(createOffering(dto, access.currentUserId()));
    }

    private ServiceOffering createOffering(ServiceWriteDTO dto, Long providerId) {
        access.requireProvider(providerId);
        var provider = locks.users(access.currentUserId(), providerId).get(providerId);
        if (!provider.isActive() || provider.getRole() != UserRole.PROVIDER) throw new ResourceNotFoundException("Prestador indisponível.");
        locks.validate(dto);
        var offering = new ServiceOffering();
        offering.setProvider(provider);
        apply(offering, dto);
        return repository.save(offering);
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public ServiceResponse update(Long id, ServiceWriteDTO dto) {
        var offering = editable(id, true);
        locks.validate(dto);
        apply(offering, dto);
        return ServiceResponse.from(repository.saveAndFlush(offering));
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public ServiceResponse update(Long id, ServiceUpdateDTO dto) {
        var offering = editable(id, false);
        locks.validate(dto);
        if (Boolean.FALSE.equals(dto.active())) {
            requireNoOpenRequests(id);
            offering.setActive(false);
        } else if (Boolean.TRUE.equals(dto.active())) {
            if (!offering.getProvider().isActive() || offering.getProvider().getRole() != UserRole.PROVIDER) {
                throw new BusinessConflictException("Um prestador ativo é necessário para publicar o serviço.");
            }
            offering.setActive(true);
        }
        apply(offering, dto.details());
        return ServiceResponse.from(repository.saveAndFlush(offering));
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public ServiceResponse patch(Long id, ServicePatchDTO dto) {
        var offering = editable(id, true);
        locks.validate(dto);
        if (dto.title() != null) offering.setTitle(dto.title());
        if (dto.description() != null) offering.setDescription(InputNormalizer.escapeHtml(dto.description()));
        if (dto.price() != null) offering.setPrice(dto.price());
        if (dto.category() != null) offering.setCategory(dto.category());
        return ServiceResponse.from(repository.saveAndFlush(offering));
    }

    /** Internal compatibility API applies the same ownership and validation as REST. */
    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public ServiceOffering save(ServiceOffering input) {
        if (input == null || input.getProvider() == null || input.getProvider().getId() == null) throw new IllegalArgumentException("Prestador obrigatório.");
        Long id = input.getId(), providerId = input.getProvider().getId();
        var dto = new ServiceWriteDTO(input.getTitle(), input.getDescription(), input.getPrice(), input.getCategory());
        boolean active = input.isActive();
        locks.detachInput(input);
        if (id == null) return createOffering(dto, providerId);
        var offering = editable(id, true);
        if (!offering.getProvider().getId().equals(providerId)) throw new AccessDeniedException("Acesso negado.");
        if (offering.isActive() != active) throw new IllegalArgumentException("Utilize a operação de desativação do serviço.");
        locks.validate(dto);
        offering.setTitle(dto.title());
        if (!java.util.Objects.equals(input.getDescription(), offering.getDescription())) {
            offering.setDescription(InputNormalizer.escapeHtml(dto.description()));
        }
        offering.setPrice(dto.price());
        offering.setCategory(dto.category());
        return repository.save(offering);
    }

    private ServiceOffering editable(Long id, boolean activeOnly) {
        Long providerId = repository.findProviderIdById(id).orElseThrow(() -> new ResourceNotFoundException("Serviço não encontrado: " + id));
        access.requireProvider(providerId);
        var provider = locks.users(access.currentUserId(), providerId).get(providerId);
        var offering = locks.service(id);
        if (activeOnly && (!offering.isActive() || !provider.isActive())) {
            throw new ResourceNotFoundException("Serviço indisponível.");
        }
        return offering;
    }

    private void apply(ServiceOffering offering, ServiceWriteDTO dto) {
        offering.setTitle(dto.title()); offering.setDescription(InputNormalizer.escapeHtml(dto.description()));
        offering.setPrice(dto.price()); offering.setCategory(dto.category());
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ServiceOffering findById(Long id) {
        return repository.findById(id).filter(s -> s.isActive() && s.getProvider().isActive() && s.getProvider().getRole() == UserRole.PROVIDER)
                .orElseThrow(() -> new ResourceNotFoundException("Serviço não encontrado: " + id));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ServiceResponse get(Long id) { return ServiceResponse.from(findById(id)); }

    @Transactional(readOnly = true)
    public ServiceResponse getVisible(Long id) {
        var offering = repository.findById(id)
                .filter(item -> access.canAccessUser(item.getProvider().getId())
                        || (item.isActive() && item.getProvider().isActive() && item.getProvider().getRole() == UserRole.PROVIDER))
                .orElseThrow(() -> new ResourceNotFoundException("Serviço não encontrado: " + id));
        return ServiceResponse.from(offering);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public PageResponse<ServiceResponse> list(ServiceCategory category, Long providerId, Pageable page) {
        return listCatalog(category, providerId, null, null, null, page);
    }

    @Transactional(readOnly = true)
    public PageResponse<ServiceResponse> listCatalog(ServiceCategory category, Long providerId,
            BigDecimal minPrice, BigDecimal maxPrice, String q, Pageable page) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice deve ser menor ou igual a maxPrice.");
        }
        String titleFragment = q == null ? "" : q.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        Specification<ServiceOffering> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            predicates.add(cb.isTrue(root.get("active")));
            predicates.add(cb.isTrue(root.get("provider").get("active")));
            predicates.add(cb.equal(root.get("provider").get("role"), UserRole.PROVIDER));
            if (category != null) predicates.add(cb.equal(root.get("category"), category));
            if (providerId != null) predicates.add(cb.equal(root.get("provider").get("id"), providerId));
            if (minPrice != null) predicates.add(cb.ge(root.<BigDecimal>get("price"), minPrice));
            if (maxPrice != null) predicates.add(cb.le(root.<BigDecimal>get("price"), maxPrice));
            if (!titleFragment.isEmpty()) {
                predicates.add(cb.like(cb.lower(root.get("title")), "%" + titleFragment + "%", '!'));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return PageResponse.from(repository.findAll(spec, page).map(ServiceResponse::from));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public List<ServiceOffering> findAll() {
        return repository.findAllByActiveTrue().stream().filter(s -> s.getProvider().isActive() && s.getProvider().getRole() == UserRole.PROVIDER).toList();
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public void delete(Long id) {
        deactivate(editable(id, true));
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'PROVIDER')")
    public void deactivate(Long id) {
        deactivate(editable(id, false));
    }

    private void deactivate(ServiceOffering offering) {
        requireNoOpenRequests(offering.getId());
        offering.setActive(false);
        repository.save(offering);
    }

    private void requireNoOpenRequests(Long id) {
        if (requests.existsByServiceIdAndStatusIn(id, ServiceRequestStatus.openStatuses())) {
            throw new BusinessConflictException("Serviço possui solicitações em andamento.");
        }
    }
}
