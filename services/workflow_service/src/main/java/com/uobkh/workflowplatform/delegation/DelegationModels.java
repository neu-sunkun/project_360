package com.uobkh.workflowplatform.delegation;

import java.time.*;
import java.util.*;

public final class DelegationModels {
    private DelegationModels() { }
    public record CoverInput(UUID groupId, String delegateId) { }
    public record SavePeriod(LocalDate fromDate, LocalDate toDate, Long revision, List<CoverInput> covers, String reason,
                             Instant startsAt, Instant endsAt, Boolean allDay) {
        public SavePeriod(LocalDate fromDate,LocalDate toDate,Long revision,List<CoverInput> covers,String reason) {
            this(fromDate,toDate,revision,covers,reason,null,null,true);
        }
        public SavePeriod {
            if(startsAt==null&&endsAt==null&&fromDate!=null&&toDate!=null){
                startsAt=fromDate.atStartOfDay(ZONE).toInstant();endsAt=toDate.plusDays(1).atStartOfDay(ZONE).toInstant();allDay=true;
            }else if(startsAt!=null&&endsAt!=null){
                fromDate=startsAt.atZone(ZONE).toLocalDate();toDate=endsAt.minusNanos(1).atZone(ZONE).toLocalDate();
                allDay=Boolean.TRUE.equals(allDay);
            }
        }
    }
    public record CancelPeriod(long revision, String reason) { }
    public record Period(UUID id, String ownerId, String ownerName, LocalDate fromDate, LocalDate toDate,
                         boolean cancelled, long revision, String status, Instant createdAt, Instant updatedAt,
                         List<Rule> covers, Instant startsAt, Instant endsAt, boolean allDay) { }
    public record Rule(UUID id, UUID periodId, String ownerId, String delegateId, String delegateName,
                       UUID groupId, String groupName, String country, String department, boolean retired, long revision,
                       String departmentOverrideActor) {
        public Rule(UUID id,UUID periodId,String ownerId,String delegateId,String delegateName,UUID groupId,String groupName,String country,String department,boolean retired,long revision){
            this(id,periodId,ownerId,delegateId,delegateName,groupId,groupName,country,department,retired,revision,null);
        }
    }
    public record Transfer(String taskId, UUID ruleId, UUID periodId, String originalAssignee, String effectiveAssignee,
                           String taskName, String taskAction, String processInstanceId, String rootProcessInstanceId,
                           String businessKey, String status) { }
    public record Audit(long id, UUID eventId, Instant occurredAt, String actorId, String actorName,
                        String ownerId, String ownerName, String delegateId, String delegateName, UUID periodId,
                        UUID ruleId, String action, String outcome, String taskId, String taskName,
                        String processInstanceId, String rootProcessInstanceId, String businessKey, String traceId,
                        String reason, String summary, Map<String,Object> beforeValues, Map<String,Object> afterValues,
                        String executionOrigin, String caseNumber, LocalDate periodFromDate, LocalDate periodToDate,
                        Instant periodStartsAt, Instant periodEndsAt) {
        public Audit withContext(String origin,String number) {
            return new Audit(id,eventId,occurredAt,actorId,actorName,ownerId,ownerName,delegateId,delegateName,periodId,
                    ruleId,action,outcome,taskId,taskName,processInstanceId,rootProcessInstanceId,businessKey,traceId,
                    reason,summary,beforeValues,afterValues,origin,number,periodFromDate,periodToDate,periodStartsAt,periodEndsAt);
        }
    }
    public record Page<T>(List<T> items, long totalElements, int page, int size) { }
    public record PeriodFilter(LocalDate fromDate, LocalDate toDate, String status, String search) { }
    public record AuditFilter(String ownerId, String delegateId, UUID periodId, String taskId, String processInstanceId,
                              String businessKey, String action, String outcome, LocalDate fromDate, LocalDate toDate, String search) { }
    public record Work(UUID id, String taskId, int attempts, UUID leaseToken, long generation) { }
    public static final ZoneId ZONE = ZoneId.of("Asia/Singapore");
    public static String status(Instant from, Instant to, boolean cancelled, Instant now) {
        if (cancelled) return "CANCELLED";
        return now.isBefore(from) ? "SCHEDULED" : !now.isBefore(to) ? "ENDED" : "ACTIVE";
    }
}
