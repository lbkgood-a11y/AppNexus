import type {
  Method,
  AxiosError,
  AxiosResponse,
  AxiosRequestConfig
} from "axios";

export type resultType = {
  accessToken?: string;
};

export type RequestMethods = Extract<
  Method,
  "get" | "post" | "put" | "delete" | "patch" | "option" | "head"
>;

export interface PureHttpError extends AxiosError {
  isCancelRequest?: boolean;
}

export interface PureHttpResponse extends AxiosResponse {
  config: PureHttpRequestConfig;
}

export interface PureHttpRequestConfig extends AxiosRequestConfig {
  beforeRequestCallback?: (request: PureHttpRequestConfig) => void;
  beforeResponseCallback?: (response: PureHttpResponse) => void;
}

export type MutationMethods = Extract<
  Method,
  "post" | "put" | "patch" | "delete"
>;

/** 统一写请求辅助选项；不触发自动网络重放，显式重试由调用方保留原幂等键。 */
export interface PureHttpMutateOptions {
  /** 可选幂等键，传入后附加到 Idempotency-Key 请求头。 */
  idempotencyKey?: string;
  /** 是否要求获取 CSRF 前后当前租户上下文保持不变（避免跨租户写入）。 */
  requireTenantStable?: boolean;
  /** 附加拦截回调配置。 */
  config?: PureHttpRequestConfig;
}

export default class PureHttp {
  request<T>(
    method: RequestMethods,
    url: string,
    param?: AxiosRequestConfig,
    axiosConfig?: PureHttpRequestConfig
  ): Promise<T>;
  mutate<T>(
    method: MutationMethods,
    url: string,
    param?: AxiosRequestConfig,
    options?: PureHttpMutateOptions
  ): Promise<T>;
  post<T, P>(
    url: string,
    params?: P,
    config?: PureHttpRequestConfig
  ): Promise<T>;
  get<T, P>(
    url: string,
    params?: P,
    config?: PureHttpRequestConfig
  ): Promise<T>;
}
