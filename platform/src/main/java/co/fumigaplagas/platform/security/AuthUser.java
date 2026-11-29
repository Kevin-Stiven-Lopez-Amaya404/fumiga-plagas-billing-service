package co.fumigaplagas.platform.security;

import java.util.UUID;

/** Identidad extraida del JWT. customerId solo para rol CUSTOMER (RN-IAM-02); technicianId solo para TECHNICIAN. */
public record AuthUser(UUID userId, String role, UUID customerId, UUID technicianId) {}
