package com.getjobs.worker.utils;

import com.getjobs.application.service.ConfigService;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.fluent.Request;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * @author loks666
 * 项目链接: <a href="https://github.com/loks666/get_jobs">https://github.com/loks666/get_jobs</a>
 *
 * 消息推送机器人：同时支持企业微信群机器人与飞书群自定义机器人。
 * 两个通道独立配置、独立开关：
 *   企业微信：HOOK_URL + BOT_IS_SEND
 *   飞书：FEISHU_HOOK_URL + FEISHU_IS_SEND
 * 每次发送前热加载配置，保证页面上保存后立即生效。
 */
@Slf4j
@Service
public class Bot {

    private static volatile Bot INSTANCE;

    private final ConfigService configService;

    @Autowired
    public Bot(ConfigService configService) {
        this.configService = configService;
        INSTANCE = this;
        reloadConfig();
    }

    /* ---------------- 配置（缓存，发送前热加载） ---------------- */
    private String hookUrl;          // 企业微信
    private boolean isSend;
    private String feishuHookUrl;    // 飞书
    private boolean feishuIsSend;

    /**
     * 从数据库配置表加载所需配置
     */
    public void reloadConfig() {
        try {
            this.hookUrl = configService.getConfigValue("HOOK_URL");
            this.isSend = parseFlag(configService.getConfigValue("BOT_IS_SEND"))
                    && hookUrl != null && !hookUrl.isBlank();

            this.feishuHookUrl = configService.getConfigValue("FEISHU_HOOK_URL");
            this.feishuIsSend = parseFlag(configService.getConfigValue("FEISHU_IS_SEND"))
                    && feishuHookUrl != null && !feishuHookUrl.isBlank();
        } catch (Exception e) {
            log.error("加载Bot配置失败: {}", e.getMessage());
            this.isSend = false;
            this.feishuIsSend = false;
        }
    }

    private boolean parseFlag(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase();
        return v.equals("1") || v.equals("true");
    }

    /* ---------------- 静态入口 ---------------- */

    public static void sendMessageByTime(String message) {
        Bot inst = INSTANCE;
        if (inst == null) {
            log.error("Bot 尚未初始化为 Spring Bean，忽略发送。");
            return;
        }
        inst.sendMessageByTimeInstance(message);
    }

    public void sendMessageByTimeInstance(String message) {
        String currentTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        sendMessageInstance(String.format("%s %s", currentTime, message));
    }

    public static void sendMessage(String message) {
        Bot inst = INSTANCE;
        if (inst == null) {
            log.warn("Bot 尚未初始化为 Spring Bean，忽略发送。");
            return;
        }
        inst.sendMessageInstance(message);
    }

    /** 推送到所有已启用的通道（企业微信 + 飞书） */
    public void sendMessageInstance(String message) {
        reloadConfig(); // 热加载：页面保存后立即生效
        boolean sent = false;

        if (isSend) {
            sendWecom(message);
            sent = true;
        }
        if (feishuIsSend) {
            sendFeishu(message);
            sent = true;
        }
        if (!sent) {
            log.debug("企业微信与飞书推送均未启用，跳过消息: {}", message);
        }
    }

    /* ---------------- 各通道实现 ---------------- */

    /** 企业微信机器人：{"msgtype":"text","text":{"content":"..."}} */
    private void sendWecom(String message) {
        try {
            String body = "{\"msgtype\":\"text\",\"text\":{\"content\":" + toJsonString(message) + "}}";
            String response = Request.post(hookUrl)
                    .bodyString(body, org.apache.hc.core5.http.ContentType.APPLICATION_JSON)
                    .execute().returnContent().asString();
            log.info("企业微信推送成功: {}", response);
        } catch (Exception e) {
            log.error("企业微信推送失败: {}", e.getMessage());
        }
    }

    /** 飞书自定义机器人：{"msg_type":"text","content":{"text":"..."}} */
    private void sendFeishu(String message) {
        try {
            String body = "{\"msg_type\":\"text\",\"content\":{\"text\":" + toJsonString(message) + "}}";
            String response = Request.post(feishuHookUrl)
                    .bodyString(body, org.apache.hc.core5.http.ContentType.APPLICATION_JSON)
                    .execute().returnContent().asString();
            log.info("飞书推送成功: {}", response);
        } catch (Exception e) {
            log.error("飞书推送失败: {}", e.getMessage());
        }
    }

    /** 把普通文本转成合法的 JSON 字符串（含引号与转义） */
    private String toJsonString(String text) {
        if (text == null) text = "";
        StringBuilder sb = new StringBuilder(text.length() + 2);
        sb.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
