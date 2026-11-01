package com.wecare.barber.repo;

import com.wecare.barber.domain.IdDocument;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdDocumentRepository extends JpaRepository<IdDocument, Long> {
}
