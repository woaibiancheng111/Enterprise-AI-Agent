package com.shixi.security;

import com.shixi.business.service.AuthService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

@Component
public class JwtAuthenticationInterceptor implements AsyncHandlerInterceptor {

    private final JwtTokenService jwtTokenService;
    private final AuthService authService;

    public JwtAuthenticationInterceptor(JwtTokenService jwtTokenService, AuthService authService) {
        this.jwtTokenService = jwtTokenService;
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                || request.getDispatcherType() == DispatcherType.ERROR
                || isPublicPath(request)) {
            return true;
        }

        String token = extractToken(request);
        CurrentUserContext.set(authService.requireActiveSession(jwtTokenService.parse(token)));
        return true;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        CurrentUserContext.clear();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        CurrentUserContext.clear();
    }

    private String extractToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return authorization.substring("Bearer ".length()).trim();
        }
        throw new UnauthorizedException("请先登录");
    }

    private boolean isPublicPath(HttpServletRequest request) {
        String path = normalizePath(request);
        return path.equals("/auth/login")
                || path.equals("/enterprise/health")
                || path.startsWith("/swagger-ui")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/webjars")
                || path.equals("/doc.html")
                || path.equals("/favicon.ico")
                || path.equals("/actuator/health");
    }

    private String normalizePath(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isBlank() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        if (path.startsWith("/api/")) {
            path = path.substring("/api".length());
        }
        return path.isBlank() ? "/" : path;
    }
}
