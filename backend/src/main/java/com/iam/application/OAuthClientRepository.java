package com.iam.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
interface OAuthClientRepository extends JpaRepository<OAuthClient, UUID> {

    Optional<OAuthClient> findByIdAndApplicationIdAndOrganizationId(UUID id, UUID applicationId, UUID organizationId);

    List<OAuthClient> findByApplicationId(UUID applicationId);
}
