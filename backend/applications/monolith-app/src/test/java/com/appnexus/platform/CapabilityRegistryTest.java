package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.platform.businessobject.CapabilityRegistry;
import com.appnexus.platform.businessobject.CapabilityRegistry.Definition;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 只读装配契约测试。真实访问控制和发布回归另由组合应用测试承担。 */
class CapabilityRegistryTest {
    @Test void unreferencedRegistrationAndFailureDoNotGrantExecution(){
        var service=mock(BusinessObjectManagement.class);
        var actor=new BusinessObjects.Context(null,UUID.randomUUID().toString(),UUID.randomUUID().toString());
        var definition=new Definition("PROBE",1,"test","健康检查","Probe",()->{throw new IllegalStateException();},false);
        var registry=new CapabilityRegistry(service,List.of(),List.of(definition));
        assertThat(registry.list(actor,true)).singleElement().satisfies(entry->{
            assertThat(entry.references()).isEmpty();
            assertThat(entry.state()).isEqualTo("UNKNOWN");
        });
        assertThat(registry.list(actor,false)).isEmpty();
        assertThatThrownBy(()->new CapabilityRegistry(service,List.of(),List.of(definition,definition)))
            .hasMessage("DUPLICATE_CAPABILITY_VERSION");
    }

    @Test void invisibleConsumerStillBlocksRemovalAndRetirement(){
        var service=mock(BusinessObjectManagement.class);
        var provider=new com.appnexus.bulkwarehousing.adapter.integration.inboundexecution.InboundReceiptOrderDeclaration();
        var retired=new Definition("CODING",1,"test","编码","Coding",()->true,true);
        assertThatThrownBy(()->new CapabilityRegistry(service,List.of(provider),List.of(retired)))
            .hasMessage("CAPABILITY_STILL_REFERENCED");
        assertThatThrownBy(()->new CapabilityRegistry(service,List.of(provider),List.of()))
            .hasMessage("REFERENCED_CAPABILITY_MISSING");
    }
}
