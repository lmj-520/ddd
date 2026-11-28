package org.example.api.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.types.enums.ResponseCode;

import java.io.Serializable;

/**
 * 统一响应结构
 * <p>
 * 对外契约的一部分，接口调用方只认 code/info/data 三个字段，
 * 不感知内部领域模型。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Response<T> implements Serializable {

    private static final long serialVersionUID = 7000723935764546321L;

    /** 响应码 */
    private String code;

    /** 响应信息 */
    private String info;

    /** 响应数据 */
    private T data;

    /**
     * 成功且带数据
     */
    public static <T> Response<T> success(T data) {
        return Response.<T>builder()
                .code(ResponseCode.SUCCESS.getCode())
                .info(ResponseCode.SUCCESS.getInfo())
                .data(data)
                .build();
    }

    /**
     * 成功且无数据
     */
    public static <T> Response<T> success() {
        return success(null);
    }

    /**
     * 失败，仅返回错误码与信息
     */
    public static <T> Response<T> build(ResponseCode responseCode) {
        return Response.<T>builder()
                .code(responseCode.getCode())
                .info(responseCode.getInfo())
                .build();
    }

    /**
     * 失败，自定义错误码与信息
     */
    public static <T> Response<T> build(String code, String info) {
        return Response.<T>builder()
                .code(code)
                .info(info)
                .build();
    }

}
