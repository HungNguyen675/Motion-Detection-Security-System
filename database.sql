-- Tạo database mới tên là CameraSecurity
CREATE DATABASE CameraSecurity;
USE CameraSecurity;

-- Tạo bảng lưu trữ lịch sử báo động
CREATE TABLE MotionLogs (
    id INT AUTO_INCREMENT PRIMARY KEY,
    detected_time DATETIME NOT NULL,
    image_path VARCHAR(255) NOT NULL
);

USE CameraSecurity;
SELECT * FROM MotionLogs;

