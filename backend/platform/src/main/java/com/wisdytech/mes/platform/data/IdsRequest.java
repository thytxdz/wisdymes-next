package com.wisdytech.mes.platform.data;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 按 ID 批量操作的请求，例如批量启用、批量停用。单条操作也用它（只传一个 ID）。
 */
public record IdsRequest(@NotEmpty @Size(max = 1000) List<Long> ids) {
}
