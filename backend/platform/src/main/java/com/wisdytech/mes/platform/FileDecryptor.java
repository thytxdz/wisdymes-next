package com.wisdytech.mes.platform;

import java.io.IOException;
import java.io.InputStream;

/**
 * 文件解密端口（第 5.3 节）。客户电脑上装有加密软件时，导入的文件需要先解密才能读取。
 * <p>
 * 平台自带的实现是原样返回。对接某家加密软件时，写一个实现类并标注 {@code @Primary}，就会替换默认实现。
 * 所有导入功能读取上传文件之前，都必须先经过这个端口。
 */
public interface FileDecryptor {

    InputStream decrypt(String filename, InputStream content) throws IOException;
}
