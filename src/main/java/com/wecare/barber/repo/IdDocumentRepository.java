package com.wecare.barber.repo;

import com.wecare.barber.domain.IdDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdDocumentRepository extends JpaRepository<IdDocument, Long> {

    @Modifying
    @Query("delete from IdDocument d where d.verification.id = :verificationId")
    int deleteByVerification(@Param("verificationId") Long verificationId);
}
