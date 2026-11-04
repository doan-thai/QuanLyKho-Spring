package com.syncstock.inventory.repository;
import com.syncstock.inventory.entity.StockTransaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;
@DataJpaTest(properties={"spring.flyway.enabled=false","spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect","spring.jpa.hibernate.ddl-auto=create-drop"},showSql=false)
class ReportHistoryRepositoryTest {
 @Autowired StockTransactionRepository repository;
 @Test void filtersBeforePagingAndOrdersEqualTimestampsById() {
  var old=LocalDateTime.of(2020,1,15,12,0);var recent=old.plusYears(5);
  for(int i=0;i<1205;i++) repository.save(StockTransaction.builder().productId(1).transactionType("EXPORT").quantity(1).transactionDate(recent).build());
  var ids=new ArrayList<Integer>();
  for(int i=0;i<205;i++) ids.add(repository.save(StockTransaction.builder().productId(1).transactionType("IMPORT").quantity(1).transactionDate(old).build()).getId());
  repository.saveAndFlush(StockTransaction.builder().productId(1).transactionType("EXPORT").quantity(1).transactionDate(old).build());
  var found=new ArrayList<Integer>();
  for(int page=0;page<3;page++) {
   var result=repository.findFilteredHistory(old.toLocalDate().atStartOfDay(),old.toLocalDate().plusDays(1).atStartOfDay(),"IMPORT",PageRequest.of(page,100));
   assertEquals(205,result.getTotalElements());
   result.forEach(tx->found.add(tx.getId()));
  }
  ids.sort(java.util.Comparator.reverseOrder());assertEquals(ids,found);assertEquals(205,new HashSet<>(found).size());
 }
}
