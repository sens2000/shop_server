package com.sens.lush.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public interface shopsrv01_Service {
    List<Map<String, Object>>   getVersion(HashMap paramMap) throws Exception;
    String   ip_update(Map<String, Object> paramMap) throws Exception;
    List<Map<String, Object>>   kind_waitinfo(HashMap paramMap) throws Exception;
    String   kind_proginfo(Map<String, Object> paramMap) throws Exception;
    String   set_kind_kj(Map<String, Object> paramMap) throws Exception;
    String   sms_date_time_add(Map<String, Object> paramMap) throws Exception;
    Long   sms_getcnt(Map<String, Object> paramMap) throws Exception;
    String   insertJepmmst(Map<String, Object> paramMap) throws Exception;

}


