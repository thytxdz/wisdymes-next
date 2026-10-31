-- 首次登录必须修改密码的标记，以及全新安装时的默认管理员账号。
-- 默认密码见 README 的"默认管理员"一节。它在所有新装系统里都相同，所以首次登录后必须修改，否则进不了系统。

alter table platform.user_account add column must_change_password boolean not null default false;
comment on column platform.user_account.must_change_password is '为真时，用户登录后必须先修改密码才能使用系统';

insert into platform.user_account (username, display_name, password_hash, must_change_password,
                                   created_by, created_at, updated_by, updated_at)
select 'admin', '系统管理员', '{bcrypt}$2a$10$JxLgM41BpDTsFBbjmHtC5OBBuFz5ss.UsMPb3c55pAzlaoKhJy4PW', true,
       'system', now(), 'system', now()
where not exists (select 1 from platform.user_account where username = 'admin' and not deleted);

insert into platform.user_role (user_id, role_id)
select u.id, r.id
from platform.user_account u
join platform.role r on r.code = 'admin' and not r.deleted
where u.username = 'admin' and not u.deleted
on conflict do nothing;
