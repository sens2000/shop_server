package com.sens.lush.service.impl;

import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Resource;

import org.mybatis.spring.SqlSessionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import com.sens.lush.shopsrv01_Controller;
import com.sens.lush.service.shopsrv01_Service;

@Service("shopsrv01_Service")
public class shopsrv01_ServiceImpl implements shopsrv01_Service {
	private static final Logger logger = LoggerFactory.getLogger(shopsrv01_Service.class);
    private static String namespace = "shopsrv01";
    
//     @Autowired
     @Resource(name = "sqlSession")
     protected SqlSessionTemplate sqlSession;

     @Resource(name = "sqlSessionIPS")  // ← IPS DB 명시적 지정!
     protected SqlSessionTemplate sqlSessionIPS;
     @Override
     @Transactional
     
     
     public List<Map<String, Object>>  getVersion(HashMap paramMap) throws Exception {
	  	 Map<String, Object>  resultMap  = new HashMap<String, Object>();
	   	 logger.info("service" + ".getVersion : "+ paramMap );
	   	 List<Map<String, Object>> list = sqlSession.selectList(namespace+ "." + "selectVersion",paramMap);
	   	 logger.info("service" + ".getVersion : "+ list );
	   	 
		 return list;
     }         

     public String ip_update(Map<String, Object> paramMap)  throws Exception {
	   	 	logger.info("service.ip_update: "+ paramMap );
			sqlSession.update(namespace + "." + "ip_update",paramMap);
			return "";
     }

     public String set_kind_kj(Map<String, Object> paramMap)  throws Exception {
	   	 	logger.info("service.set_kind_kj: "+ paramMap );
			sqlSession.update(namespace + "." + "kj_update",paramMap);
			
		   	paramMap.put("kindshop", paramMap.get("kind") + "" + paramMap.get("shopno"));
		   	paramMap.put("msg", "kjmark update");
		   	 logger.info("service" + ".set_kind_kj.insertShopmsg : "+ paramMap );
		   	 sqlSession.insert(namespace+ "." + "insertShopmsg",paramMap);
		   	 
			return "";
     }

     public String sms_date_time_add(Map<String, Object> paramMap)  throws Exception {
		   	paramMap.put("kindshop", paramMap.get("kind") + "" + paramMap.get("shopno"));
		   	paramMap.put("seq", "1");
		   	paramMap.put("stat", "");
		   	paramMap.put("remk", "");
		   	paramMap.put("cnt", "1");

	   	 	logger.info("service.sms_date_time_add.insertSmsdata: "+ paramMap );
			sqlSession.update(namespace + "." + "insertSmsdata",paramMap);
			
			logger.info("service" + ".sms_date_time_add.updateSendmst : "+ paramMap );
			sqlSession.update(namespace+ "." + "updateSendmst",paramMap);
			
			sqlSession.insert(namespace+ "." + "insertSendmst",paramMap);
		   	 
			logger.info("service" + ".sms_date_time_add.sms_cnt_update : "+ paramMap );
			sqlSession.update(namespace+ "." + "sms_cnt_update",paramMap);

			return "";
     }     
     
     public Long sms_getcnt(Map<String, Object> paramMap)  throws Exception {

		   	paramMap.put("kindshop", paramMap.get("kind") + "" + paramMap.get("shopno"));
	   	 	logger.info("service.sms_getcnt: "+ paramMap );
	   	 	
	   	    Long cnt = sqlSession.selectOne(namespace + ".selectSmscnt", paramMap);
	   	    logger.info("service" + ".sms_getcnt.insertShopmsg : "+ cnt );
	   	    return (cnt == null) ? 0L : cnt;
	   	 	
     }  	   

     public List<Map<String, Object>>  kind_waitinfo(HashMap paramMap) throws Exception {
	  	 Map<String, Object>  resultMap  = new HashMap<String, Object>();
	   	 logger.info("service" + ".kind_waitinfo : "+ paramMap );
	   	 List<Map<String, Object>> list = sqlSession.selectList(namespace+ "." + "selectShoplist",paramMap);
	   	 logger.info("service" + ".kind_waitinfo : "+ list );
	   	String msg = "";
	   	if (list != null && !list.isEmpty()) {
	   	    Object val = list.get(0).get("msg");
	   	    msg = (val == null) ? "" : String.valueOf(val);
	   		}
	   	if (!msg.trim().isEmpty()) {	   	
		   	paramMap.put("kindshop", paramMap.get("kind") + "" + paramMap.get("shopno"));
		   	paramMap.put("msg", msg);
		   	 logger.info("service" + ".kind_waitinfo.insertShopmsg : "+ paramMap );
		   	 sqlSession.insert(namespace+ "." + "insertShopmsg",paramMap);
	
		   	 sqlSession.update(namespace+ "." + "msg_update",paramMap);
	   		}
		 return list;
     }         
     
     public String kind_proginfo(Map<String, Object> paramMap)  throws Exception {
	   	 	logger.info("service.kind_proginfo: "+ paramMap );
			sqlSession.update(namespace + "." + "shop_proginfo",paramMap);
			return "";
     }

     public String insertJepmmst(Map<String, Object> paramMap)  throws Exception {
    	 logger.info("service" + ".insertJepmmst : "+ paramMap );
		sqlSession.update(namespace + "." + "InsertJepmmstJson",paramMap);

		logger.info("service" + ".insertJepmall : "+ paramMap );

		sqlSession.update(namespace + "." + "insertJepmall",paramMap);
		return "";
     }     
}

