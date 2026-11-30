package com.forestmind.controller;

import com.forestmind.service.FileService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.TimeUnit;

/** 头像图片公开访问（文件名为随机 UUID，<img> 标签无需携带 Token） */
@RestController
@RequiredArgsConstructor
public class AvatarController {
    private final FileService fileService;

    @GetMapping("/api/avatars/{fn:.+}")
    public ResponseEntity<FileSystemResource> avatar(@PathVariable String fn) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(fileService.avatarType(fn)))
                .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS))
                .body(new FileSystemResource(fileService.avatarPath(fn)));
    }
}
