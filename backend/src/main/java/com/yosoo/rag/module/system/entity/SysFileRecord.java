package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_file_record")
public class SysFileRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String originalName;
    private String storedName;
    private String fileExt;
    private Long fileSize;
    private String sha256;
    private String storageProvider;
    private String storagePath;
    private String bizModule;
    private Long uploaderId;
    private String uploaderName;
    private LocalDateTime createdAt;
}
