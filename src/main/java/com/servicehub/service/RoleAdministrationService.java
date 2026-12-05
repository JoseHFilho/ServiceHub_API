package com.servicehub.service;

import com.servicehub.exception.BusinessConflictException;
import com.servicehub.exception.ResourceNotFoundException;
import com.servicehub.model.ServiceRequestStatus;
import com.servicehub.model.User;
import com.servicehub.model.UserRole;
import com.servicehub.repository.ServiceRequestRepository;
import com.servicehub.repository.UserRepository;
import com.servicehub.security.AccessPolicy;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RoleAdministrationService {
    private final BusinessLocks locks;
    private final AccessPolicy access;
    private final UserRepository users;
    private final ServiceRequestRepository requests;
    private final UserService userService;

    public RoleAdministrationService(BusinessLocks locks, AccessPolicy access, UserRepository users,
            ServiceRequestRepository requests, UserService userService) {
        this.locks = locks;
        this.access = access;
        this.users = users;
        this.requests = requests;
        this.userService = userService;
    }

    @PreAuthorize("hasRole('ADMIN')")
    public User changeRole(Long id, UserRole role) {
        if (role == null) throw new IllegalArgumentException("O papel é obrigatório.");
        User user = lockAccount(id);
        requireDifferentAdministrator(id);
        if (user.getRole() == role) return user;
        if (requests.hasOpenRequestsForUser(id, ServiceRequestStatus.openStatuses())) {
            throw new BusinessConflictException("Papel não pode ser alterado enquanto houver solicitações abertas.");
        }
        user.setRole(role);
        users.flush();
        return user;
    }

    @PreAuthorize("hasRole('ADMIN')")
    public User setActive(Long id, boolean active) {
        User user = lockAccount(id);
        if (!active) requireDifferentAdministrator(id);
        if (user.isActive() == active) return user;
        if (active) {
            user.setActive(true);
        } else {
            userService.deactivate(user, id);
        }
        users.flush();
        return user;
    }

    @PreAuthorize("hasRole('ADMIN')")
    public void deleteUser(Long id) {
        User user = lockAccount(id);
        requireDifferentAdministrator(id);
        if (!user.isActive()) throw new ResourceNotFoundException("Usuário indisponível.");
        userService.deactivate(user, id);
    }

    private User lockAccount(Long id) {
        access.requireAdmin();
        return locks.users(access.currentUserId(), id).get(id);
    }

    private void requireDifferentAdministrator(Long id) {
        // The locked, active administrator making the change remains in the database.
        if (id.equals(access.currentUserId())) {
            throw new BusinessConflictException("Não é possível alterar o papel ou desativar a própria conta de administrador.");
        }
    }
}
