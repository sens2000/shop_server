package com.sens.lush;
import com.sens.lush.util.*;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sens.lush.service.shopsrv01_Service;
import com.sens.lush.service.codeMgr_Service;

/**
 * Handles requests for the application home page.
 */
@Controller
//@RestController
public class shopsrv01_Controller {
	
//	private static final Logger logger = LoggerFactory.getLogger(this.class);
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * Simply selects the home view to render by returning its name.
	 */
	@Resource(name = "shopsrv01_Service")
	private shopsrv01_Service Service;
	@Autowired
	private codeMgr_Service CodeMgrService;

	
	@RequestMapping(value = "/shopsrv01.do")
//	public String shopsrv01(@RequestParam Map map, Model model) {  //From을 MAP 으로 받기
	public String shopsrv01(HttpServletRequest request,Model model ) throws Exception {

		String sPage = "shopsrv01";
	    logger.info("Start Page: "+ sPage);
		
//		model.addAttribute("CODE", sId);

	    return sPage;
	}
 
	  @RequestMapping(value = "shopserver/get_version", method = RequestMethod.POST)
	  @ResponseBody
	 	public void get_version(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("get_version" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("get_version" + ".control" + ".shopno: "+ shopno);
	      
		  List<Map<String, Object>> list = Service.getVersion(map);
		    if (list == null) {
		        list = new ArrayList<>();
		    }
		    
		    String code="0";
		    String msg="OK";
		    int count = list.size();
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    result.put("data", list);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("get_version" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }
	
	  @RequestMapping(value = "shopserver/ip_update", method = RequestMethod.POST)
	  @ResponseBody
	 	public void ip_update(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("ip_update" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("ip_update" + ".control" + ".shopno: "+ shopno);
	      
	      String code="0";
		  Service.ip_update(map);
		    
		    String msg="OK";
		    int count = 1;
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("ip_update" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }
	
	  @RequestMapping(value = "shopserver/kind_waitinfo", method = RequestMethod.POST)
	  @ResponseBody
	 	public void kind_waitinfo(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("kind_waitinfo" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("kind_waitinfo" + ".control" + ".shopno: "+ shopno);
	      
		  List<Map<String, Object>> list = Service.kind_waitinfo(map);
		    if (list == null) {
		        list = new ArrayList<>();
		    }
		    
		    String code="0";
		    String msg="OK";
		    int count = list.size();
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    result.put("data", list);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("kind_waitinfo" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }

	  @RequestMapping(value = "shopserver/kind_proginfo", method = RequestMethod.POST)
	  @ResponseBody
	 	public void kind_proginfo(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("kind_proginfo" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("ip_update" + ".control" + ".shopno: "+ shopno);
	      
	      String code="0";
		  Service.kind_proginfo(map);
		    
		    String msg="OK";
		    int count = 1;
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("kind_proginfo" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }
	
	  @RequestMapping(value = "shopserver/set_kind_kj", method = RequestMethod.POST)
	  @ResponseBody
	 	public void set_kind_kj(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("set_kind_kj" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("set_kind_kj" + ".control" + ".shopno: "+ shopno);
	      
	      String code="0";
		  Service.set_kind_kj(map);
		    
		    String msg="OK";
		    int count = 1;
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("set_kind_kj" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }
	
	  @RequestMapping(value = "shopserver/sms_date_time_add", method = RequestMethod.POST)
	  @ResponseBody
	 	public void sms_date_time_add(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("sms_date_time_add" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      String memno   = (String) map.get("memno");
	      String sdate   = (String) map.get("sdate");
	      String idname;
	      switch (memno == null ? "" : memno.trim()) {
	          case "99999999":
	              idname = "매출전송";
	              break;
	          case "99999998":
	              idname = "자동회원등록전송";
	              break;
	          case "99999997":
	              idname = "자동회원매출전송";
	              break;
	          default:
	              idname = "<<NONE>>";
	      }
	      String ls_id = shopno + sdate.substring(2) + memno;
	      map.put("memname", idname);
	      map.put("sendkey", ls_id);
	      logger.info("sms_date_time_add" + ".control" + ".map: "+ map);
	      
	      Long smsCnt = Service.sms_getcnt(map);
	      logger.info("sms_date_time_add" + ".control" + ".smsCnt: "+ smsCnt);

	      String code="0";
	      String msg="OK";
	      int count = 1;
	      Map<String, Object> result = new LinkedHashMap<>();
	      if (smsCnt > 0) { 
	    	  Service.sms_date_time_add(map);
				result.put("code", code);
				result.put("msg", msg);
				result.put("count", count);
	      }	else {
				result.put("code", "1");
				result.put("msg", "메세지부톡");
				result.put("count", 0);
	      }
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("sms_date_time_add" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }

	  @RequestMapping(value = "shopserver/sms_getcnt", method = RequestMethod.POST)
	  @ResponseBody
	 	public void sms_getcnt(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("get_version" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String kind   = (String) map.get("kind");
	      logger.info("get_version" + ".control" + ".shopno: "+ shopno);

	      Long smsCnt = Service.sms_getcnt(map);
	      logger.info("sms_date_time_add" + ".control" + ".smsCnt: "+ smsCnt);
	      
	      
		    String code="0";
		    String msg="OK";
		    Long count = smsCnt;
		    
		    Map<String, Object> result = new LinkedHashMap<>();
		    result.put("code", code);
		    result.put("msg", msg);
		    result.put("count", count);
		    
		    String gSonCode = mapper.writeValueAsString(result);
			response.setContentType("application/json; charset=UTF-8");

		    PrintWriter out = response.getWriter();
		    logger.info("get_version" + ".control" + ".gSonCode: "+ gSonCode);
		    
		    out.print(gSonCode);
		    out.flush();
	  }
	
	  @RequestMapping(value = "shopserver/send_jepm_mst", method = RequestMethod.POST)
	  @ResponseBody
	  	public void send_jepm_mst(@RequestBody String jsonBody,HttpServletResponse response) throws Exception {    	
	      response.setCharacterEncoding("UTF-8");
	      response.setContentType("application/json; charset=UTF-8");

	      logger.info("send_jepm_mst" + ".control" + ".jsonBody: "+ jsonBody);
	      
	      ObjectMapper mapper = new ObjectMapper();
	      HashMap<String, Object> map = mapper.readValue(jsonBody, new TypeReference<HashMap<String, Object>>() {});
	      String shopno   = (String) map.get("shopno");
	      String proc   = (String) map.get("proc");
	      logger.info("send_jepm_mst" + ".control" + ".shopno: "+ shopno);
	      logger.info("send_jepm_mst" + ".control" + ".proc: "+ proc);
	      logger.info("send_jepm_mst" + ".control" + ".map: "+ map);

	      List<Map<String, Object>> dataList = (List<Map<String, Object>>) map.get("data");

	      for (Map<String, Object> item : dataList) {
	      	item.put("shopno", shopno);
	      	Service.insertJepmmst(item);
	      }
	      
	      String code="0";
	      String msg="OK";
	      int count = 0;
	      
	      Map<String, Object> result = new LinkedHashMap<>();
	      result.put("code", code);
	      result.put("msg", "ok");
	      result.put("count", count);
	      
	      String gSonCode = mapper.writeValueAsString(result);
	  	response.setContentType("application/json; charset=UTF-8");

	      PrintWriter out = response.getWriter();
	      logger.info("send_jepm_mst" + ".control" + ".gSonCode: "+ gSonCode);
	      
	      out.print(gSonCode);
	      out.flush();
	  	    
	  }
	  
}
