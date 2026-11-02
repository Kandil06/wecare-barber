package com.wecare.barber.repo;

import com.wecare.barber.domain.IdDocument;
import com.wecare.barber.domain.IdVerification;
import com.wecare.barber.domain.VerificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface IdVerificationRepository extends JpaRepository<IdVerification, Long> {

    Optional<IdVerification> findFirstByUserIdOrderBySubmittedAtDesc(Long userId);

    List<IdVerification> findByUserId(Long userId);

    List<IdVerification> findByStatusOrderBySubmittedAtAsc(VerificationStatus status);

    @Query("select d.side from IdDocument d where d.verification.id = :id order by d.side")
    List<IdDocument.Side> documentSides(@Param("id") Long verificationId);

    @Query("select d from IdDocument d where d.verification.id = :id and d.side = :side")
    Optional<IdDocument> document(@Param("id") Long verificationId, @Param("side") IdDocument.Side side);
}
