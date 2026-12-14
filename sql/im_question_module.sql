/*
 Navicat Premium Data Transfer

 Source Server         : InterviewMaster
 Source Server Type    : MySQL
 Source Server Version : 80036 (8.0.36)
 Source Host           : 106.53.9.56:3306
 Source Schema         : interviewmaster

 Target Server Type    : MySQL
 Target Server Version : 80036 (8.0.36)
 File Encoding         : 65001

 Date: 23/03/2026 13:37:08
*/

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------
-- Table structure for im_question_module
-- ----------------------------
DROP TABLE IF EXISTS `im_question_module`;
CREATE TABLE `im_question_module`  (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '模块ID',
  `category_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '一级分类名（如 Java 后端开发/前端开发）',
  `name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '模块名（如 Java 基础 & JVM）',
  `description` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL DEFAULT NULL COMMENT '模块描述',
  `sort` int NOT NULL DEFAULT 0 COMMENT '排序（越小越靠前）',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_module_category`(`category_name` ASC, `status` ASC) USING BTREE,
  INDEX `idx_module_sort`(`sort` ASC) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 17 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '题库模块表' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Records of im_question_module
-- ----------------------------
INSERT INTO `im_question_module` VALUES (1, 'Java基础', '异常处理', '异常处理板块', 0, 0, '2026-03-21 22:23:05', '2026-03-21 22:23:05');
INSERT INTO `im_question_module` VALUES (2, 'Java基础', '多线程', NULL, 0, 0, '2026-03-22 15:50:34', '2026-03-22 15:50:34');
INSERT INTO `im_question_module` VALUES (3, 'Java基础', '集合框架', NULL, 0, 0, '2026-03-22 15:51:04', '2026-03-22 15:51:04');
INSERT INTO `im_question_module` VALUES (4, 'Java', 'MySQL', NULL, 0, 0, '2026-03-22 16:15:00', '2026-03-22 16:15:00');
INSERT INTO `im_question_module` VALUES (5, 'Java', 'Redis', NULL, 0, 0, '2026-03-22 16:15:17', '2026-03-22 16:15:17');
INSERT INTO `im_question_module` VALUES (6, 'Java', 'Spring', NULL, 0, 0, '2026-03-22 16:15:36', '2026-03-22 16:15:36');
INSERT INTO `im_question_module` VALUES (7, '前端', 'JavaScript基础', NULL, 0, 0, '2026-03-22 16:16:05', '2026-03-22 16:16:05');
INSERT INTO `im_question_module` VALUES (8, '算法', '树', NULL, 0, 0, '2026-03-23 13:16:42', '2026-03-23 13:16:42');
INSERT INTO `im_question_module` VALUES (9, '算法', '数组', NULL, 0, 0, '2026-03-23 13:16:56', '2026-03-23 13:16:56');
INSERT INTO `im_question_module` VALUES (10, '算法', '链表', NULL, 0, 0, '2026-03-23 13:17:09', '2026-03-23 13:17:09');
INSERT INTO `im_question_module` VALUES (11, '算法', '栈与队列', NULL, 0, 0, '2026-03-23 13:17:26', '2026-03-23 13:17:26');
INSERT INTO `im_question_module` VALUES (12, '算法', '排序与查找', NULL, 0, 0, '2026-03-23 13:17:38', '2026-03-23 13:17:38');
INSERT INTO `im_question_module` VALUES (13, '算法', '动态规划', NULL, 0, 0, '2026-03-23 13:17:46', '2026-03-23 13:17:46');
INSERT INTO `im_question_module` VALUES (14, '前端', 'JavaScript 高级', NULL, 0, 0, '2026-03-23 13:18:36', '2026-03-23 13:18:36');
INSERT INTO `im_question_module` VALUES (15, '前端', 'ES6+ 新特性', NULL, 0, 0, '2026-03-23 13:18:57', '2026-03-23 13:18:57');
INSERT INTO `im_question_module` VALUES (16, '前端', '框架核心 - Vue', NULL, 0, 0, '2026-03-23 13:19:16', '2026-03-23 13:19:16');

SET FOREIGN_KEY_CHECKS = 1;
