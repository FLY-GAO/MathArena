package cn.matharena.bank;

import cn.matharena.identity.Identity.Principal;
import cn.matharena.shared.Api;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import static cn.matharena.bank.Bank.*;

@RestController
@RequestMapping("/api/v1")
class BankController {
    private final BankRepository db;
    private final PaperCache cache;

    BankController(BankRepository db, PaperCache cache) {
        this.db = db;
        this.cache = cache;
    }

    @GetMapping("/points")
    Api<?> points(@RequestParam String exam,@RequestParam int year) {
        if (!exam.matches("MATH_[123]") || year!=2027) throw invalid("请选择有效考类和题库年度");
        return Api.ok(db.points(false).stream()
                .filter(p->!exam.equals("MATH_2") || !p.subject().equals("PROBABILITY_STATS")).toList());
    }

    @GetMapping("/admin/cache-stats")
    Api<?> stats() { return Api.ok(cache.stats()); }

    private Preview preview(Ref row) {
        return new Preview(row.questionId(),cache.get(row.versionId()),row.favorite());
    }

    @GetMapping("/questions")
    Api<?> list(@AuthenticationPrincipal Principal p, @RequestParam String exam, @RequestParam(defaultValue="2027") int year,
                @RequestParam(required=false) String subject, @RequestParam(required=false) String chapterId,
                @RequestParam(required=false) String pointId, @RequestParam(required=false) Integer difficulty,
                @RequestParam(required=false) String kind, @RequestParam(defaultValue="false") boolean favorite,
                @RequestParam(defaultValue="0") long cursor, @RequestParam(defaultValue="20") int limit) {
        if (limit<1 || limit>100) throw invalid("每页 1 到 100 道题");
        var filter = new Filter(exam,year,pointId,chapterId,subject,difficulty,kind);
        var rows = db.select(p.userId(),filter,favorite,null,cursor,limit+1,false,false);
        return Api.ok(new Page(rows.stream().limit(limit).map(this::preview).toList(),
                rows.size()>limit ? rows.get(limit-1).questionId() : null));
    }

    record Page(List<Preview> items,String nextCursor) {}

    @GetMapping("/questions/{id}")
    Api<?> detail(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        return Api.ok(preview(cache.detail(p.userId(),id)));
    }

    @PutMapping("/me/favorites/{id}")
    Api<?> star(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        db.favorite(p.userId(),id,true);
        return Api.ok(Map.of("accepted",true));
    }

    @DeleteMapping("/me/favorites/{id}")
    Api<?> unstar(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        db.favorite(p.userId(),id,false);
        return Api.ok(Map.of("accepted",true));
    }
}
