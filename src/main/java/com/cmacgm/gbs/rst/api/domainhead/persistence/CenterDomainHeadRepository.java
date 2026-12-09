package com.cmacgm.gbs.rst.api.domainhead.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * LTH Center × Domain CDH mappings.
 */
public interface CenterDomainHeadRepository extends JpaRepository<CenterDomainHead, CenterDomainHead.Id> {

    /**
     * All mappings for a Center.
     *
     * @param center GBS center
     * @return mappings
     */
    List<CenterDomainHead> findByKeyCenterOrderByKeyDomainAsc(String center);

    /**
     * Mapping for one Center × Domain.
     *
     * @param center GBS center
     * @param domain GBS domain
     * @return mapping
     */
    Optional<CenterDomainHead> findByKeyCenterAndKeyDomain(String center, String domain);

    /**
     * @param ids stable audit ids
     * @return matching rows
     */
    @Query("select mapping from CenterDomainHead mapping where mapping.id in :ids")
    List<CenterDomainHead> findByStableIdIn(@Param("ids") Collection<UUID> ids);
}
