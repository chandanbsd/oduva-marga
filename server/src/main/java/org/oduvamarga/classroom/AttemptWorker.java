package org.oduvamarga.classroom;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class AttemptWorker {
    private final Attempts attempts;

    AttemptWorker(Attempts attempts) {
        this.attempts = attempts;
    }

    @Scheduled(fixedDelay = 2000)
    void closeExpiredAttempts() {
        for (int completed = 0; completed < 50 && attempts.expireNext(); completed++) {
            // Each attempt is finalized in its own transaction.
        }
    }

    @Scheduled(fixedDelay = 2000)
    void gradeSubmissions() {
        for (int completed = 0; completed < 50 && attempts.gradeNext(); completed++) {
            // Each grade is committed independently.
        }
    }
}
