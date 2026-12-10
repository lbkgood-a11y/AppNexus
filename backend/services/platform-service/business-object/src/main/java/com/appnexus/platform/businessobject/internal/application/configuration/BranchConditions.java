package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.businessobject.BusinessObjectManagement.Branch;
import java.math.BigDecimal;
import java.util.*;

/** 受控条件判定，无脚本、表达式或 SQL。全部命中分支独立投递，只有零命中才采用唯一默认分支。 */
final class BranchConditions {
  private BranchConditions(){}

  /** 限定可用字段和运算符，吨位按十进制判断，禁止把空容量当作零。 */
  static void validate(Map<String,String> fields,Branch branch){
    String op=branch.operator(),value=branch.expected(),field=branch.field();
    if(op==null||value==null||field==null||value.length()>100||value.codePoints().anyMatch(Character::isISOControl))
      throw invalid();
    if(Set.of("ALWAYS","ELSE").contains(op)){
      if(!field.isEmpty()||!value.isEmpty())throw invalid();
      return;
    }
    String kind=fields.get(field);
    if(kind==null||value.isBlank())throw invalid();
    if("TONNES".equals(kind)){
      if(!Set.of("EQ","NE","GT","GE","LT","LE").contains(op)||!value.matches("[0-9]{1,18}([.][0-9]{1,6})?"))throw invalid();
    }else if("BOOLEAN".equals(kind)){
      if(!Set.of("EQ","NE").contains(op)||!Set.of("true","false").contains(value))throw invalid();
    }else if(!Set.of("EQ","NE","STARTS_WITH").contains(op))throw invalid();
  }

  static List<Branch> match(List<Branch> branches,Map<String,String> facts){
    var matched=branches.stream().filter(b->accepts(b,facts)).toList();
    return matched.isEmpty()?branches.stream().filter(b->"ELSE".equals(b.operator())).toList():matched;
  }

  private static boolean accepts(Branch b,Map<String,String> facts){
    if("ALWAYS".equals(b.operator()))return true;
    if("ELSE".equals(b.operator()))return false;
    var value=facts.get(b.field());
    if(value==null)throw new SecurityException();
    if(value.isBlank())return false;
    if("STARTS_WITH".equals(b.operator()))return value.startsWith(b.expected());
    int compare="capacity".equals(b.field())?new BigDecimal(value).compareTo(new BigDecimal(b.expected())):value.compareTo(b.expected());
    return switch(b.operator()){
      case "EQ" -> compare==0;
      case "NE" -> compare!=0;
      case "GT" -> compare>0;
      case "GE" -> compare>=0;
      case "LT" -> compare<0;
      case "LE" -> compare<=0;
      default -> throw invalid();
    };
  }
  private static Rejection invalid(){return new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");}
}
