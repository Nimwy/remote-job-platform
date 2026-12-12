-- Chạy một lần khi volume postgres còn trống.
-- Mỗi service sở hữu database riêng; không service nào đọc DB của service khác.
CREATE DATABASE auth_service;
CREATE DATABASE job_service;
