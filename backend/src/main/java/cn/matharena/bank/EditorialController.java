package cn.matharena.bank;

import cn.matharena.shared.*;
import cn.matharena.identity.Identity.Principal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import static cn.matharena.bank.EditorialService.*;

@RestController
@RequestMapping("/api/v1/admin")
class EditorialController {
    private final EditorialService editor;
    private final BankRepository bank;
    private final Commands commands;
    private final PaperCache cache;

    EditorialController(EditorialService editor,BankRepository bank,Commands commands,PaperCache cache) {
        this.cache=cache;
        this.editor=editor;
        this.bank=bank;
        this.commands=commands;
    }

    @GetMapping("/points")
    Api<?> points() { return Api.ok(bank.points(true)); }

    @PostMapping("/points")
    Api<?> createPoint(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                       @RequestBody PointEdit e) {
        return commands.run(p.userId(),key,"point",e,()->editor.edit(p.userId(),null,e));
    }

    @PutMapping("/points/{id}")
    Api<?> editPoint(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                     @PathVariable long id,@RequestBody PointEdit e) {
        var result=commands.run(p.userId(),key,"point/"+id,e,()->editor.edit(p.userId(),id,e));
        cache.catalogChanged();
        return result;
    }

    @GetMapping("/versions")
    Api<?> versions(@RequestParam(required=false) Long questionId,@RequestParam(required=false) String state,
                    @RequestParam(defaultValue="9223372036854775807") long cursor,@RequestParam(defaultValue="20") int limit) {
        return Api.ok(editor.page(questionId,state,cursor,limit));
    }

    @PostMapping("/versions")
    Api<?> create(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@RequestBody Bank.Draft draft) {
        return commands.run(p.userId(),key,"draft",draft,()->editor.draft(p.userId(),draft));
    }

    @PostMapping("/versions/{id}/{action:publish|reject}")
    Api<?> decide(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                  @PathVariable long id,@PathVariable String action,@RequestBody Decision decision) {
        var result=commands.run(p.userId(),key,action+"/"+id,decision,()->editor.decide(p.userId(),id,action,decision));
        if ("publish".equals(action)) cache.catalogChanged();
        return result;
    }

    @PostMapping("/questions/{id}/retire")
    Api<?> retire(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                  @PathVariable long id,@RequestBody Decision decision) {
        return commands.run(p.userId(),key,"retire/"+id,decision,()->editor.decide(p.userId(),id,"retire",decision));
    }

    @PostMapping("/imports")
    Api<?> preview(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@RequestBody Import input) {
        return commands.run(p.userId(),key,"import",input,()->editor.preview(p.userId(),input));
    }

    @PostMapping("/imports/{id}/commit")
    Api<?> commit(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@PathVariable long id) {
        return commands.run(p.userId(),key,"commit/"+id,id,()->editor.commit(p.userId(),id));
    }
}
