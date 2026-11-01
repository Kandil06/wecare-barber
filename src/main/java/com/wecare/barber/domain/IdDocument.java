package com.wecare.barber.domain;

import jakarta.persistence.*;

/**
 * A photo or PDF of one side of an ID. Kept apart from {@link IdVerification} so listing
 * verifications doesn't load the files.
 */
@Entity
@Table(name = "id_documents", uniqueConstraints = @UniqueConstraint(columnNames = {"verification_id", "side"}))
public class IdDocument {

    public static final int MAX_BYTES = 5 * 1024 * 1024;

    public enum Side { FRONT, BACK }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private IdVerification verification;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Side side;

    @Column(nullable = false)
    private String contentType;

    @Column(nullable = false, length = MAX_BYTES)
    private byte[] data;

    protected IdDocument() {
    }

    public IdDocument(IdVerification verification, Side side, String contentType, byte[] data) {
        this.verification = verification;
        this.side = side;
        this.contentType = contentType;
        this.data = data;
    }

    public Long getId() { return id; }
    public IdVerification getVerification() { return verification; }
    public Side getSide() { return side; }
    public String getContentType() { return contentType; }
    public byte[] getData() { return data; }
}
