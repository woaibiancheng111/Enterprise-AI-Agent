package com.shixi.controller;

import com.shixi.business.service.AdminUserService;
import com.shixi.business.service.EmployeeImportService;
import com.shixi.security.AccessPermission;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("admin")
public class AdminController {

    private final AdminUserService adminUserService;
    private final EmployeeImportService employeeImportService;

    public AdminController(AdminUserService adminUserService, EmployeeImportService employeeImportService) {
        this.adminUserService = adminUserService;
        this.employeeImportService = employeeImportService;
    }

    @GetMapping(value = "/employees/template", produces = "text/csv;charset=UTF-8")
    public String template() {
        requireUserManage();
        return "\uFEFF" + String.join(",", EmployeeImportService.COLUMNS) + "\r\n";
    }

    @PostMapping(value = "/employees/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult importEmployees(@RequestParam("file") MultipartFile file) {
        requireUserManage();
        return new ImportResult(employeeImportService.importEmployees(file));
    }

    public record ImportResult(int imported) {}

    @GetMapping("/users")
    public UserListResponse users() {
        requireUserManage();
        List<AdminUserService.UserAccount> users = adminUserService.listUsers();
        return new UserListResponse(true, users.size(), users);
    }

    @PatchMapping("/users/{userId}/access")
    public AdminUserService.UserAccount updateAccess(
            @PathVariable String userId,
            @RequestBody UpdateAccessRequest request) {
        CurrentUser actor = requireUserManage();
        if (request == null || (request.role() == null && request.enabled() == null)) {
            throw new IllegalArgumentException("role 和 enabled 至少提供一项");
        }
        return adminUserService.updateAccess(actor, userId, request.role(), request.enabled());
    }

    private CurrentUser requireUserManage() {
        CurrentUser user = CurrentUserContext.require();
        if (!user.hasPermission(AccessPermission.USER_MANAGE)) {
            throw new ForbiddenException("当前账号无权管理系统账号");
        }
        return user;
    }

    public record UserListResponse(
            boolean success,
            int count,
            List<AdminUserService.UserAccount> users) {
    }

    public record UpdateAccessRequest(String role, Boolean enabled) {
    }
}
