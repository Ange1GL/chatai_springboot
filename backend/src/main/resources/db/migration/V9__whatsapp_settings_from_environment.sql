-- The WhatsApp credentials are no longer stored in the database: they come from environment variables
-- (WHATSAPP_VERIFY_TOKEN, WHATSAPP_APP_SECRET, SYSTEM_USER_EMPLOYEE_META, WHATSAPP_PHONE_NUMBER_ID), so nothing has to be encrypted.
-- Dropping the columns also erases any encrypted credentials a previous version saved.
alter table shop_settings drop column if exists wa_phone_number_id;
alter table shop_settings drop column if exists wa_credentials_encrypted;
