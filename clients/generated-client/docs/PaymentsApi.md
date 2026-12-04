# PaymentsApi

All URIs are relative to *https://api.example.com/v1*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**processPayment**](PaymentsApi.md#processPayment) | **POST** /credit-card-authorizer/authorize | Authorize and process credit card payment, called by shoppinCart.checkout. Internal API |
| [**processPaymentWithHttpInfo**](PaymentsApi.md#processPaymentWithHttpInfo) | **POST** /credit-card-authorizer/authorize | Authorize and process credit card payment, called by shoppinCart.checkout. Internal API |



## processPayment

> void processPayment(processPaymentRequest, idempotencyKey)

Authorize and process credit card payment, called by shoppinCart.checkout. Internal API

Process payment for a shopping cart using credit card information

### Example

```java
// Import classes:
import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.Configuration;
import io.swagger.client.auth.*;
import io.swagger.client.models.*;
import io.swagger.client.api.PaymentsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://api.example.com/v1");
        
        // Configure API key authorization: ApiKeyAuth
        ApiKeyAuth ApiKeyAuth = (ApiKeyAuth) defaultClient.getAuthentication("ApiKeyAuth");
        ApiKeyAuth.setApiKey("YOUR API KEY");
        // Uncomment the following line to set a prefix for the API key, e.g. "Token" (defaults to null)
        //ApiKeyAuth.setApiKeyPrefix("Token");

        // Configure HTTP bearer authorization: BearerAuth
        HttpBearerAuth BearerAuth = (HttpBearerAuth) defaultClient.getAuthentication("BearerAuth");
        BearerAuth.setBearerToken("BEARER TOKEN");

        PaymentsApi apiInstance = new PaymentsApi(defaultClient);
        ProcessPaymentRequest processPaymentRequest = new ProcessPaymentRequest(); // ProcessPaymentRequest | 
        String idempotencyKey = "3f1c2a9e-5b7d-4e2a-9c1f-8d6b0a4e2f10"; // String | Makes retries safe. A request with the key and card number of an earlier one gets that request's result again instead of a new authorization; with another card number it gets 422.
        try {
            apiInstance.processPayment(processPaymentRequest, idempotencyKey);
        } catch (ApiException e) {
            System.err.println("Exception when calling PaymentsApi#processPayment");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **processPaymentRequest** | [**ProcessPaymentRequest**](ProcessPaymentRequest.md)|  | |
| **idempotencyKey** | **String**| Makes retries safe. A request with the key and card number of an earlier one gets that request&#39;s result again instead of a new authorization; with another card number it gets 422. | [optional] |

### Return type


null (empty response body)

### Authorization

[ApiKeyAuth](../README.md#ApiKeyAuth), [BearerAuth](../README.md#BearerAuth)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | Payment authorized successfully |  * Idempotent-Replayed - &#x60;true&#x60; when this is the kept result of an earlier request with the same Idempotency-Key <br>  |
| **400** | Invalid payment information, or an Idempotency-Key that is empty or longer than 255 characters |  -  |
| **402** | Payment declined |  * Idempotent-Replayed - &#x60;true&#x60; when this is the kept result of an earlier request with the same Idempotency-Key <br>  |
| **422** | The Idempotency-Key was first used with another card number |  -  |
| **500** | Internal server error |  -  |

## processPaymentWithHttpInfo

> ApiResponse<Void> processPayment processPaymentWithHttpInfo(processPaymentRequest, idempotencyKey)

Authorize and process credit card payment, called by shoppinCart.checkout. Internal API

Process payment for a shopping cart using credit card information

### Example

```java
// Import classes:
import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.Configuration;
import io.swagger.client.auth.*;
import io.swagger.client.models.*;
import io.swagger.client.api.PaymentsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://api.example.com/v1");
        
        // Configure API key authorization: ApiKeyAuth
        ApiKeyAuth ApiKeyAuth = (ApiKeyAuth) defaultClient.getAuthentication("ApiKeyAuth");
        ApiKeyAuth.setApiKey("YOUR API KEY");
        // Uncomment the following line to set a prefix for the API key, e.g. "Token" (defaults to null)
        //ApiKeyAuth.setApiKeyPrefix("Token");

        // Configure HTTP bearer authorization: BearerAuth
        HttpBearerAuth BearerAuth = (HttpBearerAuth) defaultClient.getAuthentication("BearerAuth");
        BearerAuth.setBearerToken("BEARER TOKEN");

        PaymentsApi apiInstance = new PaymentsApi(defaultClient);
        ProcessPaymentRequest processPaymentRequest = new ProcessPaymentRequest(); // ProcessPaymentRequest | 
        String idempotencyKey = "3f1c2a9e-5b7d-4e2a-9c1f-8d6b0a4e2f10"; // String | Makes retries safe. A request with the key and card number of an earlier one gets that request's result again instead of a new authorization; with another card number it gets 422.
        try {
            ApiResponse<Void> response = apiInstance.processPaymentWithHttpInfo(processPaymentRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
        } catch (ApiException e) {
            System.err.println("Exception when calling PaymentsApi#processPayment");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **processPaymentRequest** | [**ProcessPaymentRequest**](ProcessPaymentRequest.md)|  | |
| **idempotencyKey** | **String**| Makes retries safe. A request with the key and card number of an earlier one gets that request&#39;s result again instead of a new authorization; with another card number it gets 422. | [optional] |

### Return type


ApiResponse<Void>

### Authorization

[ApiKeyAuth](../README.md#ApiKeyAuth), [BearerAuth](../README.md#BearerAuth)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | Payment authorized successfully |  * Idempotent-Replayed - &#x60;true&#x60; when this is the kept result of an earlier request with the same Idempotency-Key <br>  |
| **400** | Invalid payment information, or an Idempotency-Key that is empty or longer than 255 characters |  -  |
| **402** | Payment declined |  * Idempotent-Replayed - &#x60;true&#x60; when this is the kept result of an earlier request with the same Idempotency-Key <br>  |
| **422** | The Idempotency-Key was first used with another card number |  -  |
| **500** | Internal server error |  -  |

