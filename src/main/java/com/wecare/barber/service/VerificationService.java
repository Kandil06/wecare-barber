package com.wecare.barber.service;

import com.wecare.barber.domain.*;
import com.wecare.barber.dto.Dtos.MyVerificationResponse;
import com.wecare.barber.dto.Dtos.VerificationResponse;
import com.wecare.barber.repo.IdDocumentRepository;
import com.wecare.barber.repo.IdVerificationRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Shop owners send a photo of their ID; an admin approves or rejects it. Until it's approved
 * the owner's shops are hidden from customers (see {@link Shop#isListed()}).
 */
@Service
@Transactional
public class VerificationService {

    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    private final IdVerificationRepository verifications;
    private final IdDocumentRepository documents;
    private final UserRepository users;
    private final ShopRepository shops;
    private final NotificationService notifications;
    private final Clock clock;

    public VerificationService(IdVerificationRepository verifications, IdDocumentRepository documents,
                               UserRepository users, ShopRepository shops, NotificationService notifications,
                               Clock clock) {
        this.verifications = verifications;
        this.documents = documents;
        this.users = users;
        this.shops = shops;
        this.notifications = notifications;
        this.clock = clock;
    }

    public MyVerificationResponse submit(AuthUser caller, String idNumber, MultipartFile front, MultipartFile back) {
        User owner = users.findById(caller.id()).orElseThrow(() -> ApiException.notFound("User"));
        if (owner.getRole() != Role.SHOP_OWNER) {
            throw ApiException.badRequest("Only shop owners send ID verification");
        }
        switch (owner.getVerificationStatus()) {
            case PENDING -> throw ApiException.conflict("Your ID is already being reviewed");
            case APPROVED -> throw ApiException.conflict("Your ID is already verified");
            default -> { }
        }
        String number = idNumber == null ? "" : idNumber.replaceAll("\\s", "");
        if (!number.matches("[A-Za-z0-9]{5,30}")) {
            throw ApiException.badRequest("Enter your national ID or passport number (5-30 letters or digits)");
        }
        if (front == null || front.isEmpty()) {
            throw ApiException.badRequest("Add a photo of the front of your ID");
        }

        IdVerification v = verifications.save(new IdVerification(owner, number));
        documents.save(document(v, IdDocument.Side.FRONT, front));
        if (back != null && !back.isEmpty()) {
            documents.save(document(v, IdDocument.Side.BACK, back));
        }
        owner.setVerificationStatus(VerificationStatus.PENDING);
        for (User admin : users.findByRoleIn(List.of(Role.ADMIN, Role.MODERATOR))) {
            notifications.notify(admin, NotificationType.VERIFICATION_SUBMITTED, owner.getFullName());
        }
        return mine(caller);
    }

    @Transactional(readOnly = true)
    public MyVerificationResponse mine(AuthUser caller) {
        User owner = users.findById(caller.id()).orElseThrow(() -> ApiException.notFound("User"));
        var latest = verifications.findFirstByUserIdOrderBySubmittedAtDesc(owner.getId());
        return new MyVerificationResponse(owner.getVerificationStatus(),
                latest.map(IdVerification::getRejectionReason).orElse(null),
                latest.map(IdVerification::getSubmittedAt).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<VerificationResponse> list(VerificationStatus status) {
        return verifications.findByStatusOrderBySubmittedAtAsc(status).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public IdDocument document(Long verificationId, IdDocument.Side side) {
        return verifications.document(verificationId, side).orElseThrow(() -> ApiException.notFound("Document"));
    }

    public VerificationResponse approve(AuthUser admin, Long id) {
        IdVerification v = pending(id);
        review(v, admin, VerificationStatus.APPROVED);
        notifications.notify(v.getUser(), NotificationType.VERIFICATION_APPROVED, (String) null);
        return response(v);
    }

    public VerificationResponse reject(AuthUser admin, Long id, String reason) {
        IdVerification v = pending(id);
        v.setRejectionReason(reason.trim());
        review(v, admin, VerificationStatus.REJECTED);
        notifications.notify(v.getUser(), NotificationType.VERIFICATION_REJECTED, v.getRejectionReason());
        return response(v);
    }

    private IdVerification pending(Long id) {
        IdVerification v = verifications.findById(id).orElseThrow(() -> ApiException.notFound("Verification"));
        if (v.getStatus() != VerificationStatus.PENDING) {
            throw ApiException.badRequest("This verification was already " + v.getStatus());
        }
        return v;
    }

    private void review(IdVerification v, AuthUser admin, VerificationStatus result) {
        v.setStatus(result);
        v.setReviewedAt(Instant.now(clock));
        v.setReviewedBy(admin.email());
        v.getUser().setVerificationStatus(result);
    }

    private VerificationResponse response(IdVerification v) {
        User u = v.getUser();
        return new VerificationResponse(v.getId(), u.getId(), u.getFullName(), u.getEmail(), u.getPhone(),
                v.getIdNumber(), v.getStatus(), v.getRejectionReason(), v.getSubmittedAt(), v.getReviewedAt(),
                shops.findByOwnerId(u.getId()).stream().map(Shop::getName).toList(),
                verifications.documentSides(v.getId()));
    }

    private static IdDocument document(IdVerification v, IdDocument.Side side, MultipartFile file) {
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!ALLOWED_TYPES.contains(type)) {
            throw ApiException.badRequest("ID must be a JPG, PNG, WEBP photo or a PDF");
        }
        if (file.getSize() > IdDocument.MAX_BYTES) {
            throw ApiException.badRequest("Each ID file must be 5 MB or smaller");
        }
        try {
            return new IdDocument(v, side, type, file.getBytes());
        } catch (IOException e) {
            throw ApiException.badRequest("Could not read the uploaded file");
        }
    }
}
