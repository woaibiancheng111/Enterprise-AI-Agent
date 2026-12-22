package com.shixi.business.service;

import com.shixi.business.entity.EmployeeUserEntity;
import com.shixi.business.mapper.EmployeeUserMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

@Component
@Profile("!demo")
public class InitialAdmin implements ApplicationRunner {
    private final EmployeeUserMapper users;
    private final Environment environment;

    public InitialAdmin(EmployeeUserMapper users, Environment environment) {
        this.users = users;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.selectCount(null) > 0) return;
        String initialPassword = environment.getProperty("INITIAL_ADMIN_PASSWORD", "");
        if (initialPassword.isBlank()) {
            throw new IllegalStateException("新业务库需要设置 INITIAL_ADMIN_PASSWORD 以创建首个管理员");
        }
        users.insert(new EmployeeUserEntity(UUID.randomUUID().toString(), "admin",
                AuthService.hashNewPassword(initialPassword), null, "系统管理员", "ADMIN", true, LocalDateTime.now()));
    }
}
