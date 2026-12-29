package edu.netwatch.model;

import edu.netwatch.dto.Api.Reading;
import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "measurements", indexes = @Index(name = "idx_history", columnList = "device_id, measured_at DESC, id DESC"))
public class Measurement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    public Device device;
    @Column(name = "measured_at", nullable = false)
    public Instant measuredAt;
    public double cpu;
    public double memory;
    public long bytesIn;
    public long bytesOut;

    protected Measurement() {}

    public Measurement(Device device, Reading reading) {
        this.device = device;
        measuredAt = reading.measuredAt();
        cpu = reading.cpu();
        memory = reading.memory();
        bytesIn = reading.bytesIn();
        bytesOut = reading.bytesOut();
    }
}
