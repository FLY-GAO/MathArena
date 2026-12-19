package cn.matharena;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class MathArenaApplication {
    public static void main(String[] args) {
        var context = SpringApplication.run(MathArenaApplication.class, args);
        if (context.getEnvironment().getProperty("ma.bootstrap-admin", Boolean.class, false)) {
            context.close();
        }
    }

    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }
}
