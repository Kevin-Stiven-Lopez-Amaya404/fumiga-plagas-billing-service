package co.fumigaplagas.platform.security;

import java.util.List;
import java.util.UUID;

/**
 * Identidad extraida del JWT. customerId y siteIds solo para rol CUSTOMER (RN-IAM-02: ve solo las sedes asignadas);
 * technicianId solo para TECHNICIAN.
 */
public record AuthUser(UUID userId, String role, UUID customerId, UUID technicianId, List<UUID> siteIds) {

    /** true si el usuario puede ver esa sede. Para roles que no son cliente no hay restriccion por sede. */
    public boolean canSee(UUID siteId) {
        return !"CUSTOMER".equals(role) || siteIds.contains(siteId);
    }
}
