package edu.netwatch.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "devices", indexes = @Index(columnList = "status,last_seen"))
public class Device {
    public enum Status { ONLINE, OFFLINE, DISCONNECTED }

    @Id
    private String id;
    @Column(nullable = false)
    public String name;
    @Column(nullable = false, unique = true, length = 64)
    private String keyHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status;
    @Column(nullable = false)
    public Instant registeredAt;
    @Column(name = "last_seen", nullable = false)
    public Instant lastSeen;
    // Only conditional updates own this slot. A heartbeat must never overwrite it.
    @Column(updatable = false)
    public Long activeCommandId;
    @Version
    private Long version;

    protected Device() {}

    public Device(String id, String name, String keyHash) {
        this.id = id;
        this.name = name;
        this.keyHash = keyHash;
        status = Status.ONLINE;
        registeredAt = lastSeen = Instant.now();
    }

    public String getId() { return id; }
}
