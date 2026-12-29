package edu.netwatch.monitoring;

import edu.netwatch.config.Settings;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.slf4j.*;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class TimingAspect {
    private static final Logger log = LoggerFactory.getLogger(TimingAspect.class);
    private final Settings settings;

    public TimingAspect(Settings settings) { this.settings = settings; }

    @Around("execution(public * edu.netwatch.service.*.*(..))")
    public Object measure(ProceedingJoinPoint call) throws Throwable {
        long start = System.nanoTime();
        try {
            return call.proceed();
        } finally {
            double ms = (System.nanoTime() - start) / 1_000_000.0;
            if (ms > settings.slowMs()) log.warn("Slow {} elapsed={}ms", call.getSignature().toShortString(), ms);
        }
    }
}
