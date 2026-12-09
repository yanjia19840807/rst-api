package com.cmacgm.gbs.rst.api.domainhead.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterLth;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * One LTH mapping per Center.
 */
public interface CenterLthRepository extends JpaRepository<CenterLth, String> {

    /**
     * @param ids stable audit ids
     * @return matching rows
     */
    @Query("select mapping from CenterLth mapping where mapping.id in :ids")
    List<CenterLth> findByStableIdIn(@Param("ids") Collection<UUID> ids);
}
