package com.scaleurl.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.entity.AuditLog;
import com.scaleurl.repository.AuditLogRepository;

/** Persists security-relevant and administrative events. Never pass secrets in details. */
@Service
public class AuditService {

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(UUID actorId, String action, String targetType, Object targetId, String details) {
        repository.save(new AuditLog(actorId, action, targetType, targetId == null ? null : targetId.toString(), details));
    }
}
