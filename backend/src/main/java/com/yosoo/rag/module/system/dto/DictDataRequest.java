package com.yosoo.rag.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DictDataRequest {

    private String dictType;

    @NotBlank(message = "字典标签不能为空")
    private String dictLabel;

    @NotBlank(message = "字典键值不能为空")
    private String dictValue;

    private String tagTheme;
    private Integer sortOrder;
    private Boolean enabled;
    private Boolean isDefault;
    private String remark;
}
