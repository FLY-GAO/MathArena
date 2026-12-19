package cn.matharena.identity;

import jakarta.validation.Validator;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AdminBootstrap {
    // 独立的容器内 CLI。只从终端或 stdin 读取，绝不经由公开注册入口授予角色。
    @Bean
    @ConditionalOnProperty(name="ma.bootstrap-admin", havingValue="true")
    ApplicationRunner createAdmin(IdentityService service, Validator validator) {
        return args -> {
            Console console = System.console();
            String login;
            String password;
            if (console != null) {
                login = console.readLine("Admin login: ");
                char[] secret = console.readPassword("Password: ");
                password = new String(secret);
                Arrays.fill(secret, ' ');
            } else {
                var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
                login = input.readLine();
                password = input.readLine();
            }
            var form = new Identity.Registration(login, password, "管理员");
            if (!validator.validate(form).isEmpty()) throw new IllegalArgumentException("Invalid admin credentials");
            service.register(form, Identity.Role.ADMIN);
            System.out.println("Administrator created");
        };
    }
}
