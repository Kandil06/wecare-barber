package com.wecare.barber.repo;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.DepositStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** Read-only, platform-wide queries for the admin reports. JPQL only, so they run on H2 and PostgreSQL alike. */
public interface AdminReportRepository extends Repository<Booking, Long> {

    /** [role, count] for accounts that haven't been deleted. */
    @Query("select u.role, count(u) from User u where u.deletedAt is null group by u.role")
    List<Object[]> countUsersByRole();

    @Query("select count(s) from Shop s")
    long countShops();

    /** Shops customers can find: switched on, owner's ID approved, owner not banned or deleted. */
    @Query("""
            select count(s) from Shop s
            where s.active = true
              and s.owner.verificationStatus = com.wecare.barber.domain.VerificationStatus.APPROVED
              and s.owner.bannedAt is null
              and s.owner.deletedAt is null
            """)
    long countListedShops();

    /** [status, count] for bookings starting in [from, to). */
    @Query("""
            select b.status, count(b) from Booking b
            where b.startTime >= :from and b.startTime < :to
            group by b.status
            """)
    List<Object[]> countBookingsByStatus(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** [depositStatus, count, sum of depositAmount] for deposits paid in [from, to). */
    @Query("""
            select b.depositStatus, count(b), coalesce(sum(b.depositAmount), 0) from Booking b
            where b.depositStatus in :statuses
              and b.depositPaidAt >= :from and b.depositPaidAt < :to
            group by b.depositStatus
            """)
    List<Object[]> sumDepositsByStatus(@Param("statuses") Collection<DepositStatus> statuses,
                                       @Param("from") Instant from, @Param("to") Instant to);

    @EntityGraph(attributePaths = {"shop", "customer"})
    Page<Booking> findByStartTimeGreaterThanEqualAndStartTimeLessThan(LocalDateTime from, LocalDateTime to, Pageable page);

    @EntityGraph(attributePaths = {"shop", "customer"})
    Page<Booking> findByStatusAndStartTimeGreaterThanEqualAndStartTimeLessThan(BookingStatus status, LocalDateTime from,
                                                                               LocalDateTime to, Pageable page);

    /** Deposits that went through the payment provider (paid, then maybe refunded or kept), by when they were paid. */
    @EntityGraph(attributePaths = {"shop", "customer"})
    Page<Booking> findByDepositStatusInAndDepositPaidAtGreaterThanEqualAndDepositPaidAtLessThan(
            Collection<DepositStatus> statuses, Instant from, Instant to, Pageable page);
}
