package com.wecare.barber.repo;

import com.wecare.barber.domain.BarberContract;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public interface BarberContractRepository extends JpaRepository<BarberContract, Long> {

    /** Soonest end date first, so contracts that need renewing are at the top. */
    @Query("""
            select c from BarberContract c
            join fetch c.owner
            left join fetch c.shop
            order by c.endDate asc, c.id asc
            """)
    List<BarberContract> findAllWithOwner();

    /** Running on the given day (start and end dates included). */
    @Query("select count(c) from BarberContract c where c.startDate <= :day and c.endDate >= :day")
    long countActiveOn(@Param("day") LocalDate day);

    /** Running on the given day and ending on or before {@code until}. */
    @Query("select count(c) from BarberContract c where c.startDate <= :day and c.endDate >= :day and c.endDate <= :until")
    long countActiveEndingBy(@Param("day") LocalDate day, @Param("until") LocalDate until);

    /** Contract money received in [from, to). */
    @Query("select coalesce(sum(c.feeEgp), 0) from BarberContract c where c.paidAt >= :from and c.paidAt < :to")
    BigDecimal sumPaidBetween(@Param("from") Instant from, @Param("to") Instant to);

    @Query("select count(c) from BarberContract c where c.paidAt >= :from and c.paidAt < :to")
    long countPaidBetween(@Param("from") Instant from, @Param("to") Instant to);
}
