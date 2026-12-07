package dev.clearline.switchsvc;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
class Scheduling {
    @Bean ThreadPoolTaskScheduler taskScheduler() { return scheduler("payments-"); }
    @Bean ThreadPoolTaskScheduler relayScheduler() { return scheduler("outbox-"); }
    private ThreadPoolTaskScheduler scheduler(String prefix) {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix(prefix);
        return scheduler;
    }
}
