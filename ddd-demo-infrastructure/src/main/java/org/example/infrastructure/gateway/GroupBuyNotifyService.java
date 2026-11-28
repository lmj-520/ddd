package org.example.infrastructure.gateway;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.stereotype.Service;

/**
 * 拼团回调服务
 * <p>
 * 底层 HTTP 发送工具：把 JSON 请求体 POST 到对接方地址，返回响应内容。
 * 不含分布式锁与重试调度，那部分由上层任务组件负责。
 * </p>
 */
@Slf4j
@Service
public class GroupBuyNotifyService {

    private static final MediaType JSON = MediaType.parse("application/json");

    @Resource
    private OkHttpClient okHttpClient;

    /**
     * 向对接方发起回调
     *
     * @param apiUrl          回调地址
     * @param notifyRequestDTOJSON 回调请求体（JSON）
     * @return 对接方响应内容
     */
    public String groupBuyNotify(String apiUrl, String notifyRequestDTOJSON) throws Exception {
        try {
            // 1. 构建请求
            RequestBody body = RequestBody.create(JSON, notifyRequestDTOJSON);
            Request request = new Request.Builder()
                    .url(apiUrl)
                    .post(body)
                    .addHeader("content-type", "application/json")
                    .build();

            // 2. 调用接口（Response 必须关闭，否则连接泄漏）
            try (Response response = okHttpClient.newCall(request).execute()) {
                return response.body().string();
            }
        } catch (Exception e) {
            log.error("拼团回调 HTTP 接口服务异常 {}", apiUrl, e);
            throw new AppException(ResponseCode.HTTP_EXCEPTION);
        }
    }

}
