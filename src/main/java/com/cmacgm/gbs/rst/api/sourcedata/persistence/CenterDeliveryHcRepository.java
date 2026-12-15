package com.cmacgm.gbs.rst.api.sourcedata.persistence;

import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Center Delivery HC lines.
 */
public interface CenterDeliveryHcRepository extends JpaRepository<CenterDeliveryHc, CenterDeliveryHc.Id> {

    /**
     * Delivery HC of one center in the ACTIVE SKPI snapshot.
     *
     * @param center GBS center
     * @param q text matched against PL3, carrier, site, or country; blank skips this clause
     * @param pl3Code PL3 code fragment; blank skips this clause
     * @param carrier carrier fragment; blank skips this clause
     * @param site site fragment; blank skips this clause
     * @param customerCountry country fragment; blank skips this clause
     * @param pageable page
     * @return HC lines
     */
    @Query(
            value = """
                    select h
                    from CenterDeliveryHc h, SourceSnapshot r
                    where h.id.syncRunId = r.id
                      and r.kind = 'SHARED_KPI'
                      and r.status = 'ACTIVE'
                      and h.id.center = :center
                      and (:q = ''
                           or lower(h.id.pl3Code) like lower(concat('%', :q, '%'))
                           or lower(h.id.carrier) like lower(concat('%', :q, '%'))
                           or lower(h.id.site) like lower(concat('%', :q, '%'))
                           or lower(h.id.customerCountry) like lower(concat('%', :q, '%')))
                      and (:pl3Code = '' or lower(h.id.pl3Code) like lower(concat('%', :pl3Code, '%')))
                      and (:carrier = '' or lower(h.id.carrier) like lower(concat('%', :carrier, '%')))
                      and (:site = '' or lower(h.id.site) like lower(concat('%', :site, '%')))
                      and (:customerCountry = ''
                           or lower(h.id.customerCountry) like lower(concat('%', :customerCountry, '%')))
                    order by h.id.pl3Code, h.id.carrier, h.id.site, h.id.customerCountry
                    """,
            countQuery = """
                    select count(h)
                    from CenterDeliveryHc h, SourceSnapshot r
                    where h.id.syncRunId = r.id
                      and r.kind = 'SHARED_KPI'
                      and r.status = 'ACTIVE'
                      and h.id.center = :center
                      and (:q = ''
                           or lower(h.id.pl3Code) like lower(concat('%', :q, '%'))
                           or lower(h.id.carrier) like lower(concat('%', :q, '%'))
                           or lower(h.id.site) like lower(concat('%', :q, '%'))
                           or lower(h.id.customerCountry) like lower(concat('%', :q, '%')))
                      and (:pl3Code = '' or lower(h.id.pl3Code) like lower(concat('%', :pl3Code, '%')))
                      and (:carrier = '' or lower(h.id.carrier) like lower(concat('%', :carrier, '%')))
                      and (:site = '' or lower(h.id.site) like lower(concat('%', :site, '%')))
                      and (:customerCountry = ''
                           or lower(h.id.customerCountry) like lower(concat('%', :customerCountry, '%')))
                    """)
    Page<CenterDeliveryHc> searchActive(
            @Param("center") String center,
            @Param("q") String q,
            @Param("pl3Code") String pl3Code,
            @Param("carrier") String carrier,
            @Param("site") String site,
            @Param("customerCountry") String customerCountry,
            Pageable pageable);

    /**
     * Delivery HC lines in the ACTIVE SKPI snapshot.
     *
     * @return HC lines
     */
    @Query("""
            select h
            from CenterDeliveryHc h, SourceSnapshot r
            where h.id.syncRunId = r.id
              and r.kind = 'SHARED_KPI'
              and r.status = 'ACTIVE'
            order by h.id.center, h.id.pl3Code, h.id.carrier, h.id.site, h.id.customerCountry
            """)
    List<CenterDeliveryHc> findActive();

    /**
     * Delivery HC lines for one center and process in the ACTIVE SKPI snapshot.
     *
     * @param center GBS center
     * @param pl3Code process level 3
     * @return HC lines
     */
    @Query("""
            select h
            from CenterDeliveryHc h, SourceSnapshot r
            where h.id.syncRunId = r.id
              and r.kind = 'SHARED_KPI'
              and r.status = 'ACTIVE'
              and h.id.center = :center
              and h.id.pl3Code = :pl3Code
            order by h.id.carrier, h.id.site, h.id.customerCountry
            """)
    List<CenterDeliveryHc> findActiveByCenterAndPl3(
            @Param("center") String center, @Param("pl3Code") String pl3Code);

    /**
     * Customer countries for one center and process in the ACTIVE SKPI snapshot.
     *
     * @param center GBS center
     * @param pl3Code process level 3
     * @return countries
     */
    @Query("""
            select distinct h.id.customerCountry
            from CenterDeliveryHc h, SourceSnapshot r
            where h.id.syncRunId = r.id
              and r.kind = 'SHARED_KPI'
              and r.status = 'ACTIVE'
              and h.id.center = :center
              and h.id.pl3Code = :pl3Code
            order by h.id.customerCountry
            """)
    List<String> findActiveCountries(@Param("center") String center, @Param("pl3Code") String pl3Code);

    /**
     * @param snapshotId snapshot
     * @return every Delivery HC line on that snapshot
     */
    @Query("select h from CenterDeliveryHc h where h.id.syncRunId = :snapshotId")
    List<CenterDeliveryHc> findBySnapshotId(@Param("snapshotId") UUID snapshotId);
}
