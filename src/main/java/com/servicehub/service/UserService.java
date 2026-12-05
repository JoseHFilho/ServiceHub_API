package com.servicehub.service;

import com.servicehub.exception.EmailAlreadyExistsException;
import com.servicehub.exception.BusinessConflictException;
import com.servicehub.exception.ResourceNotFoundException;
import com.servicehub.model.ServiceRequestStatus;
import com.servicehub.model.User;
import com.servicehub.model.dto.UserDTO;
import com.servicehub.model.dto.UserPatchDTO;
import com.servicehub.model.dto.UserProfileDTO;
import com.servicehub.model.dto.UserRegistrationDTO;
import com.servicehub.model.dto.ProviderResponse;
import com.servicehub.model.dto.PageResponse;
import com.servicehub.model.UserRole;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.servicehub.repository.UserRepository;
import com.servicehub.repository.ServiceOfferingRepository;
import com.servicehub.repository.ServiceRequestRepository;
import com.servicehub.security.PasswordHashService;
import com.servicehub.security.AccessPolicy;
import com.servicehub.validation.InputNormalizer;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
@Validated
public class UserService {
    private final UserRepository userRepository;
    private final PasswordHashService passwordHashService;
    private final ServiceOfferingRepository serviceOfferingRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final AccessPolicy access;

    public UserService(UserRepository userRepository, PasswordHashService passwordHashService,
            ServiceOfferingRepository serviceOfferingRepository, ServiceRequestRepository serviceRequestRepository,
            AccessPolicy access) {
        this.userRepository = userRepository;
        this.passwordHashService = passwordHashService;
        this.serviceOfferingRepository = serviceOfferingRepository;
        this.serviceRequestRepository = serviceRequestRepository;
        this.access = access;
    }

    @PreAuthorize("permitAll()")
    public User createUser(@Valid @NotNull UserDTO dto) {
        requireDto(dto);
        return createUser(dto.getFullName(), dto.getEmail(), dto.getPassword(), UserRole.CLIENT);
    }

    @PreAuthorize("permitAll()")
    public User register(@Valid @NotNull UserRegistrationDTO dto) {
        return createUser(dto.fullName(), dto.email(), dto.password(), UserRole.valueOf(dto.role().name()));
    }

    boolean createFirstAdmin(UserDTO dto) {
        if (userRepository.countByRoleAndActiveTrue(UserRole.ADMIN) != 0) return false;
        createUser(dto.getFullName(), dto.getEmail(), dto.getPassword(), UserRole.ADMIN);
        return true;
    }

    private User createUser(String nameInput, String emailInput, String password, UserRole role) {
        requireText(nameInput, "O nome completo é obrigatório.");
        requireText(emailInput, "O e-mail é obrigatório.");

        String fullName = InputNormalizer.name(nameInput);
        String email = normalizeEmail(emailInput);
        validateUserFields(fullName, email);
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyExistsException("E-mail já cadastrado.");
        }

        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setRole(role);
        user.setPasswordHash(passwordHashService.hash(password));
        try {
            return userRepository.save(user);
        } catch (DataIntegrityViolationException exception) {
            // An insert racing the uniqueness check is still a duplicate registration.
            if (exception.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new EmailAlreadyExistsException("E-mail já cadastrado.");
            }
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@access.canAccessUser(#id)")
    public User findById(Long id) {
        access.requireUser(id);
        return findById(id, false);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@access.canAccessUser(#id)")
    public User findProfile(Long id) {
        access.requireUser(id);
        return findById(id, access.isAdmin());
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public User findCurrentUser() {
        access.requireAuthenticated();
        Long id = access.currentUserId();
        if (id == null) throw new BadCredentialsException("Credenciais inválidas.");
        return userRepository.findById(id)
                .filter(user -> user.isActive() && user.getCredentialVersion() == access.currentCredentialVersion())
                .orElseThrow(() -> new BadCredentialsException("Credenciais inválidas."));
    }

    private User findById(Long id, boolean includeInactive) {
        return userRepository.findById(id)
                .filter(user -> includeInactive || user.isActive())
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado: " + id));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public List<User> findAll() {
        access.requireAdmin();
        return userRepository.findAllByActiveTrue();
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public Page<User> findAll(Pageable pageable) {
        access.requireAdmin();
        return userRepository.findAll(pageable);
    }

    @PreAuthorize("@access.canAccessUser(#id)")
    public User updateProfile(Long id, @Valid @NotNull UserProfileDTO profile) {
        access.requireUser(id);
        User user = findForUpdate(id, access.isAdmin());
        user.setFullName(profile.fullName());
        user.setPhone(profile.phone());
        user.setBio(InputNormalizer.escapeHtml(profile.bio()));
        user.setAvatarUrl(profile.avatarUrl());
        return userRepository.saveAndFlush(user);
    }

    @PreAuthorize("@access.canAccessUser(#id)")
    public User updateUser(Long id, @Valid @NotNull UserDTO dto) {
        access.requireUser(id);
        requireDto(dto);
        User user = findForUpdate(id);
        requireText(dto.getFullName(), "O nome completo é obrigatório.");
        requireText(dto.getEmail(), "O e-mail é obrigatório.");
        requireText(dto.getPassword(), "A senha é obrigatória.");
        return applyChanges(user, dto.getFullName(), dto.getEmail(), dto.getPassword());
    }

    @PreAuthorize("@access.canAccessUser(#id)")
    public User patchUser(Long id, @Valid @NotNull UserPatchDTO dto) {
        access.requireUser(id);
        User user = findForUpdate(id);
        if (dto == null || (dto.fullName() == null && dto.email() == null && dto.password() == null)) {
            throw new IllegalArgumentException("Informe ao menos um campo para atualizar.");
        }
        return applyChanges(user, dto.fullName(), dto.email(), dto.password());
    }

    private User applyChanges(User user, String nameInput, String emailInput, String passwordInput) {
        if (nameInput != null) {
            requireText(nameInput, "O nome completo é obrigatório.");
            String fullName = InputNormalizer.name(nameInput);
            validateFullName(fullName);
            user.setFullName(fullName);
        }
        if (emailInput != null) {
            requireText(emailInput, "O e-mail é obrigatório.");
            String email = normalizeEmail(emailInput);
            validateEmail(email);
            if (!email.equals(user.getEmail()) && userRepository.existsByEmail(email)) {
                throw new EmailAlreadyExistsException("E-mail já cadastrado.");
            }
            user.setEmail(email);
        }
        if (passwordInput != null) {
            user.setPasswordHash(passwordHashService.hash(passwordInput));
            user.setCredentialVersion(Math.incrementExact(user.getCredentialVersion()));
        }

        return userRepository.save(user);
    }

    @PreAuthorize("@access.canAccessUser(#id)")
    public void deleteUser(Long id) {
        access.requireUser(id);
        User user = findForUpdate(id);
        if (user.getRole() == UserRole.ADMIN) {
            throw new BusinessConflictException("Um administrador deve ser desativado por outro administrador.");
        }
        deactivate(user, id);
    }

    void deactivate(User user, Long id) {
        if (serviceRequestRepository.hasOpenRequestsForUser(id, ServiceRequestStatus.openStatuses())) {
            throw new BusinessConflictException("Usuário possui solicitações em andamento.");
        }
        var offerings = serviceOfferingRepository.findByProviderIdAndActiveTrue(id);
        offerings.forEach(offering -> offering.setActive(false));
        serviceOfferingRepository.saveAll(offerings);
        user.setActive(false);
        user.setCredentialVersion(Math.incrementExact(user.getCredentialVersion()));
        userRepository.save(user);
    }

    private String normalizeEmail(String email) {
        return InputNormalizer.email(email);
    }

    private User findForUpdate(Long id) {
        return findForUpdate(id, false);
    }

    private User findForUpdate(Long id, boolean includeInactive) {
        User user = userRepository.findLockedById(id).filter(candidate -> includeInactive || candidate.isActive())
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado: " + id));
        if (id.equals(access.currentUserId()) && user.getCredentialVersion() != access.currentCredentialVersion()) {
            throw new BadCredentialsException("Credenciais inválidas.");
        }
        return user;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public PageResponse<ProviderResponse> publicProviders(Pageable page) {
        return PageResponse.from(userRepository.findPublicProviders(UserRole.PROVIDER, page));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ProviderResponse publicProvider(Long id) {
        return publicProvidersByIds(List.of(id)).values().stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Prestador indisponível."));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Map<Long, ProviderResponse> publicProvidersByIds(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return userRepository.findPublicProvidersByIds(ids, UserRole.PROVIDER).stream()
                .collect(Collectors.toMap(ProviderResponse::id, Function.identity()));
    }

    private void requireDto(UserDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Os dados do usuário são obrigatórios.");
        }
    }

    private void validateUserFields(String fullName, String email) {
        validateFullName(fullName);
        validateEmail(email);
    }

    private void validateFullName(String fullName) {
        if (!fullName.matches("^[^<>\\p{Cntrl}]*$")) {
            throw new IllegalArgumentException("O nome completo contém caracteres não permitidos.");
        }
        if (fullName.length() > 100) {
            throw new IllegalArgumentException("O nome completo deve ter no máximo 100 caracteres.");
        }
    }

    private void validateEmail(String email) {
        if (email.length() > 255 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("Informe um e-mail válido.");
        }
    }

    private void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }
}
