INSERT IGNORE INTO tb_roles (role_id, name) VALUES (1, 'ADMIN');
INSERT IGNORE INTO tb_roles (role_id, name) VALUES (2, 'BASIC');
INSERT IGNORE INTO tb_roles (role_id, name) VALUES (3, 'DRIVER');
ALTER TABLE tb_deliveries MODIFY COLUMN status VARCHAR(32) NOT NULL;