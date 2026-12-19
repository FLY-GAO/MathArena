package cn.matharena.identity;

import cn.matharena.shared.Api;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, IdentityService service, ObjectMapper json,
                              @Value("${ma.port}") int port, @Value("${ma.cookie-secure}") boolean secure) throws Exception {
        String scheme = secure ? "https://" : "http://";
        var origins = Set.of(scheme + "127.0.0.1:" + port, scheme + "localhost:" + port);
        // 无服务器 HttpSession。Cookie 写入仅用于认证端点，所有写请求强制同源。
        return http.csrf(c -> c.disable())
                .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .authorizeHttpRequests(c -> c
                        .requestMatchers(HttpMethod.GET, "/health/ready", "/api/v1/auth/config").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login",
                                "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/me", "/api/v1/me/profile").authenticated()
                        .requestMatchers("/api/v1/me/**", "/api/v1/points", "/api/v1/questions/**",
                                "/api/v1/practices", "/api/v1/active", "/api/v1/attempts/**",
                                "/api/v1/ws-tickets", "/api/v1/tickets/**", "/api/v1/invitations/**",
                                "/api/v1/duels/**","/api/v1/rankings").hasRole("STUDENT")
                        .anyRequest().denyAll())
                .exceptionHandling(c -> c
                        .authenticationEntryPoint((req, res, e) -> error(json, res, 401, "UNAUTHORIZED", "请先登录"))
                        .accessDeniedHandler((req, res, e) -> error(json, res, 403, "FORBIDDEN", "当前账号无权访问")))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                            throws IOException, ServletException {
                        try (var ignored = MDC.putCloseable("traceId", UUID.randomUUID().toString())) {
                            res.setHeader("X-Trace-Id", Api.trace());
                            if (!"GET".equals(req.getMethod()) && !origins.contains(Objects.toString(req.getHeader("Origin"), ""))) {
                                error(json, res, 403, "INVALID_ORIGIN", "请求来源不受信任");
                                return;
                            }
                            String header = req.getHeader("Authorization");
                            if (header != null && header.startsWith("Bearer ")) {
                                try {
                                    var principal = service.authenticate(header.substring(7));
                                    var roles = List.of(new SimpleGrantedAuthority("ROLE_" + principal.role()));
                                    SecurityContextHolder.getContext().setAuthentication(
                                            UsernamePasswordAuthenticationToken.authenticated(principal, null, roles));
                                } catch (Api.Failure e) {
                                    error(json, res, e.status, e.code, e.getMessage());
                                    return;
                                } catch (org.springframework.dao.DataAccessException e) {
                                    error(json, res, 503, "UNAVAILABLE", "暂时无法验证会话");
                                    return;
                                }
                            }
                            chain.doFilter(req, res);
                        }
                    }
                }, UsernamePasswordAuthenticationFilter.class).build();
    }

    private static void error(ObjectMapper mapper, HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getOutputStream(), Api.error(code, message));
    }
}
