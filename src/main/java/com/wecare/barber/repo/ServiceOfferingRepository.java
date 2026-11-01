package com.wecare.barber.repo;

import com.wecare.barber.domain.ServiceOffering;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ServiceOfferingRepository extends JpaRepository<ServiceOffering, Long> {

    List<ServiceOffering> findByShopIdAndActiveTrue(Long shopId);

    List<ServiceOffering> findByShopIdAndIdIn(Long shopId, Collection<Long> ids);
}
