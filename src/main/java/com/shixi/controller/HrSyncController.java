package com.shixi.controller;

import com.shixi.business.service.HrDirectorySync;
import com.shixi.security.*;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("admin/hr-sync")
public class HrSyncController {
    private final HrDirectorySync sync;

    public HrSyncController(HrDirectorySync sync) {
        this.sync = sync;
    }

    private String actor() {
        var user = CurrentUserContext.require();
        if (!user.hasPermission(AccessPermission.USER_MANAGE)) throw new ForbiddenException("仅管理员可同步组织档案");
        return user.userId();
    }

    @GetMapping
    public List<HrDirectorySync.Receipt> recent() {
        actor();
        return sync.recent();
    }

    @PostMapping
    public HrDirectorySync.Result submit(@RequestBody HrDirectorySync.Batch batch,
                                         @RequestParam(defaultValue="true") boolean preview) {
        return sync.process(batch, preview, actor());
    }
}
