package cn.matharena.ranking;

import cn.matharena.bank.Bank;
import cn.matharena.shared.Api;
import cn.matharena.identity.Identity.Principal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class Boards {
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final Clock clock;
    private final String prefix;

    public Boards(StringRedisTemplate redis,JdbcTemplate db,Clock clock,@Value("${MA_DATABASE:matharena}") String database) {
        this.redis=redis; this.db=db; this.clock=clock;
        prefix=database.equals("matharena")?"ma:v1:rank:":"ma:test:v1:rank:";
    }
    record Entry(long user,int score) {}
    record Row(long rank,String nickname,int score) {}
    record Board(List<Row> items,Row self,String nextCursor,Instant asOf,boolean degraded) {}
    // 同一修订的分页和本人排名在一次读取中完成。limit 已限制为 100，避免脚本遍历整榜。
    private static final DefaultRedisScript<List> READ_PAGE=new DefaultRedisScript<>("""
        local total=redis.call('ZCARD',KEYS[1])
        if total==0 then return {} end
        local rank=redis.call('ZRANK',KEYS[1],ARGV[3])
        local score=rank and redis.call('ZSCORE',KEYS[1],ARGV[3]) or '0'
        return {total,rank or -1,score,redis.call('ZRANGE',KEYS[1],ARGV[1],ARGV[2],'WITHSCORES')}
        """,List.class);

    private Board cached(String key,long user,int cursor,int limit) {
        List<?> result=redis.execute(READ_PAGE,List.of(key),""+cursor,""+(cursor+limit-1),member(user));
        if(result==null || result.isEmpty())return null;
        long total=(Long)result.get(0), rank=(Long)result.get(1);
        List<?> pairs=(List<?>)result.get(3);
        List<Entry> page=new ArrayList<>(pairs.size()/2);
        for(int i=0;i<pairs.size();i+=2)
            page.add(new Entry(Long.parseLong((String)pairs.get(i)),-Integer.parseInt((String)pairs.get(i+1))));
        return view(page,user,rank<0?null:rank,rank<0?null:-Integer.parseInt((String)result.get(2)),cursor,total,false);
    }

    public static LocalDate first(LocalDate today,String period) {
        return switch(period) {
            case "WEEK" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "MONTH" -> today.withDayOfMonth(1);
            case "ALL" -> LocalDate.of(1000,1,1);
            default -> throw Bank.invalid("排行周期无效");
        };
    }
    private List<Entry> scores(String type,String exam,String period,LocalDate start,LocalDate today) {
        // 只展示有评级流水的学生。所有榜单采用相同的稳定并列顺序。
        String sql=type.equals("CHECKIN")?
            "SELECT user_id,COUNT(*) AS points FROM checkin WHERE study_day BETWEEN ? AND ? GROUP BY user_id":
            period.equals("ALL")?
            """
            SELECT d.user_id,d.elo AS points FROM duel_rating d WHERE d.exam=?
            AND EXISTS(SELECT 1 FROM rating_ledger l WHERE l.user_id=d.user_id AND l.exam=d.exam)
            """:
            "SELECT user_id,SUM(delta) AS points FROM rating_ledger WHERE exam=? AND study_day BETWEEN ? AND ? GROUP BY user_id";
        Object[] args=type.equals("CHECKIN")?new Object[]{start,today}:
                period.equals("ALL")?new Object[]{exam}:new Object[]{exam,start,today};
        return db.query(sql+" ORDER BY points DESC,user_id",(r,i)->new Entry(r.getLong(1),r.getInt(2)),args);
    }
    private String member(long user) { return String.format(Locale.ROOT,"%020d",user); }
    private void publish(String key,List<Entry> entries) {
        if(entries.isEmpty())return;
        String temp=key+":"+UUID.randomUUID();
        Set<ZSetOperations.TypedTuple<String>> tuples=new LinkedHashSet<>();
        for(Entry e:entries)tuples.add(ZSetOperations.TypedTuple.of(member(e.user()),-(double)e.score()));
        redis.opsForZSet().add(temp,tuples);
        redis.expire(temp,Duration.ofMinutes(15));
        redis.rename(temp,key);
    }
    private Board view(List<Entry> page,long user,Long rank,Integer score,int offset,long total,boolean degraded) {
        var ids=new HashSet<Long>();
        ids.add(user);
        page.forEach(entry->ids.add(entry.user()));
        Map<Long,String> names=new HashMap<>();
        String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        db.query("SELECT id,nickname FROM account WHERE id IN ("+placeholders+")",rs->{names.put(rs.getLong(1),rs.getString(2));},ids.toArray());
        List<Row> rows=new ArrayList<>();
        for(Entry e:page)rows.add(new Row(offset+rows.size()+1L,names.get(e.user()),e.score()));
        int end=offset+page.size();
        return new Board(rows,rank==null?null:new Row(rank+1,names.get(user),score),end<total?""+end:null,clock.instant(),degraded);
    }
    @GetMapping("/api/v1/rankings")
    Api<?> list(@AuthenticationPrincipal Principal p,@RequestParam String type,@RequestParam String period,
                @RequestParam(required=false) String exam,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        if(cursor<0||cursor>100000000||limit<1||limit>100||!Set.of("CHECKIN","ELO").contains(type)||
            ("ELO".equals(type)&&(exam==null||!exam.matches("MATH_[123]"))))throw Bank.invalid("请核对考类和分页参数");
        long user=p.userId();
        LocalDate today=LocalDate.now(clock),start=first(today,period);
        long revision=db.queryForObject("SELECT revision FROM board_revision WHERE id=1",Long.class);
        String key=prefix+type+":"+("ELO".equals(type)?exam:"GLOBAL")+":"+period+":"+start+":"+revision;
        List<Entry> source=null;
        try {
            Board page=cached(key,user,cursor,limit);
            if(page!=null)return Api.ok(page);
            source=scores(type,exam,period,start,today);
            if(source.isEmpty())return Api.ok(new Board(List.of(),null,null,clock.instant(),false));
            publish(key,source);
            page=cached(key,user,cursor,limit);
            if(page==null)throw new IllegalStateException("expired board");
            return Api.ok(page);
        } catch(org.springframework.dao.DataAccessException|IllegalStateException|NumberFormatException ex) {
            if(source==null)source=scores(type,exam,period,start,today);
            Long rank=null;
            Integer score=null;
            for(int i=0;i<source.size();i++)if(source.get(i).user()==user){rank=(long)i;score=source.get(i).score();}
            return Api.ok(view(source.stream().skip(cursor).limit(limit).toList(),user,rank,score,cursor,source.size(),true));
        }
    }
}
