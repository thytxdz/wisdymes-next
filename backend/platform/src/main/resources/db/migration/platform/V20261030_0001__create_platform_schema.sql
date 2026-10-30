-- platform 模块的第一个迁移：只建 schema，表在后续迁移中按功能逐个加入
create schema if not exists platform;
