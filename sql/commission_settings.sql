/*
 Navicat Premium Data Transfer

 Source Server         : newruidao111
 Source Server Type    : PostgreSQL
 Source Server Version : 160010 (160010)
 Source Host           : 8.140.210.30:5432
 Source Catalog        : newruidao111
 Source Schema         : public

 Target Server Type    : PostgreSQL
 Target Server Version : 160010 (160010)
 File Encoding         : 65001

 Date: 02/06/2026 14:45:59
*/


-- ----------------------------
-- Table structure for commission_settings
-- ----------------------------
DROP TABLE IF EXISTS "public"."commission_settings";
CREATE TABLE "public"."commission_settings" (
  "id" int8 NOT NULL DEFAULT nextval('commission_settings_id_seq'::regclass),
  "rate" numeric(5,2),
  "sort" int4 NOT NULL DEFAULT 1,
  "handler_level" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "case_type" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "business_type" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "application_type" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "case_coefficient" int8 NOT NULL,
  "matter_coefficient" int8 NOT NULL,
  "processing_matter" varchar(100) COLLATE "pg_catalog"."default" NOT NULL,
  "case_stage" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "commission_type" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "piece_ratio" numeric(5,2) NOT NULL,
  "piece_points" numeric(10,2) NOT NULL,
  "country" varchar(50) COLLATE "pg_catalog"."default" NOT NULL,
  "is_valid" bool NOT NULL DEFAULT true,
  "created_by" int8,
  "updated_by" int8,
  "created_at" timestamp(0),
  "updated_at" timestamp(0)
)
;
COMMENT ON COLUMN "public"."commission_settings"."rate" IS '比例';
COMMENT ON COLUMN "public"."commission_settings"."sort" IS '排序';
COMMENT ON COLUMN "public"."commission_settings"."handler_level" IS '处理人等级';
COMMENT ON COLUMN "public"."commission_settings"."case_type" IS '项目类型';
COMMENT ON COLUMN "public"."commission_settings"."business_type" IS '业务类型';
COMMENT ON COLUMN "public"."commission_settings"."application_type" IS '申请类型';
COMMENT ON COLUMN "public"."commission_settings"."case_coefficient" IS '项目系数';
COMMENT ON COLUMN "public"."commission_settings"."matter_coefficient" IS '处理事项系数';
COMMENT ON COLUMN "public"."commission_settings"."processing_matter" IS '处理事项';
COMMENT ON COLUMN "public"."commission_settings"."case_stage" IS '项目阶段';
COMMENT ON COLUMN "public"."commission_settings"."commission_type" IS '提成类型';
COMMENT ON COLUMN "public"."commission_settings"."piece_ratio" IS '按件比例';
COMMENT ON COLUMN "public"."commission_settings"."piece_points" IS '按件点数';
COMMENT ON COLUMN "public"."commission_settings"."country" IS '国家（地区）';
COMMENT ON COLUMN "public"."commission_settings"."is_valid" IS '是否有效';
COMMENT ON COLUMN "public"."commission_settings"."created_by" IS '创建人名称';
COMMENT ON COLUMN "public"."commission_settings"."updated_by" IS '更新人名称';
COMMENT ON TABLE "public"."commission_settings" IS '专业提成配置设置';

-- ----------------------------
-- Records of commission_settings
-- ----------------------------
INSERT INTO "public"."commission_settings" VALUES (16, NULL, 6, '1', '商标', '普通新申请', '1', 1, 12, '取得副本', '第2年年费', '6', 5.00, 100.00, 'CN', 't', 6, 2, '2026-03-24 14:33:01', '2026-03-30 11:29:23');
INSERT INTO "public"."commission_settings" VALUES (15, NULL, 7, '3', '专利', '代缴年费案件', '1', 1, 1, '缴年费', '第2年年费', '10', 5.00, 100.00, 'US', 't', 25, 36, '2026-03-17 17:40:46', '2026-04-28 10:40:58');
INSERT INTO "public"."commission_settings" VALUES (17, NULL, 1, '2', '专利', '高价值', '发明', 1, 11, '无效答辩', '', '6', 0.20, 2.00, '所有(ALL)', 't', 30, 30, '2026-04-30 08:57:58', '2026-04-30 08:57:58');
INSERT INTO "public"."commission_settings" VALUES (14, NULL, 1, '1', '专利', '普通申请优审', '外观设计', 10, 11, '翻译', '第1年年费', '6', 5.00, 100.00, 'CN', 'f', 25, 25, '2026-03-17 17:40:14', '2026-06-02 12:39:36');

-- ----------------------------
-- Indexes structure for table commission_settings
-- ----------------------------
CREATE INDEX "commission_settings_is_valid_sort_index" ON "public"."commission_settings" USING btree (
  "is_valid" "pg_catalog"."bool_ops" ASC NULLS LAST,
  "sort" "pg_catalog"."int4_ops" ASC NULLS LAST
);

-- ----------------------------
-- Primary Key structure for table commission_settings
-- ----------------------------
ALTER TABLE "public"."commission_settings" ADD CONSTRAINT "commission_settings_pkey" PRIMARY KEY ("id");
