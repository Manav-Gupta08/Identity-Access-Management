package com.iam.authorization.role;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
interface RoleRepository extends JpaRepository<Role, UUID> {

    /** Finds a role the organization may use: its own or a built-in one. */
    @Query("select r from Role r where r.id = :id and (r.organizationId is null or r.organizationId = :organizationId)")
    Optional<Role> findVisible(UUID id, UUID organizationId);

    @Query(
            "select r from Role r where r.id in :ids and (r.organizationId is null or r.organizationId = :organizationId)")
    List<Role> findAllVisible(Collection<UUID> ids, UUID organizationId);

    Optional<Role> findByKeyAndOrganizationIdIsNull(String key);

    boolean existsByOrganizationIdAndApplicationIdIsNullAndKey(UUID organizationId, String key);

    boolean existsByApplicationIdAndKey(UUID applicationId, String key);
}
