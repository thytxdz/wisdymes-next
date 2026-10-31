package com.wisdytech.mes.platform.file;

import com.wisdytech.mes.platform.FileDecryptor;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * 默认的文件解密实现：不解密，原样返回。对接加密软件时用 {@code @Primary} 的实现替换它。
 */
@Component
class PassThroughFileDecryptor implements FileDecryptor {

    @Override
    public InputStream decrypt(String filename, InputStream content) {
        return content;
    }
}
