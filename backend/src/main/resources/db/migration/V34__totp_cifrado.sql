-- El secreto TOTP del super admin se guarda cifrado (AES-GCM, "v1:" + Base64): necesita más espacio.
ALTER TABLE super_admins ALTER COLUMN totp_secreto TYPE VARCHAR(200);
