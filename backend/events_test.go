package main
import "testing"
func TestEventHubIsolationAndBounds(t *testing.T){
 var h eventHub
 a,done,ok:=h.subscribe("a");if !ok{t.Fatal("subscribe")};defer done()
 b,doneB,ok:=h.subscribe("b");if !ok{t.Fatal("subscribe b")};defer doneB()
 for i:=0;i<100;i++{h.notify("a")}
 select{case <-a:default:t.Fatal("missing event")}
 select{case <-a:t.Fatal("not coalesced");default:}
 select{case <-b:t.Fatal("cross-user event");default:}
 for i:=0;i<3;i++{_,release,ok:=h.subscribe("a");if !ok{t.Fatal("early limit")};defer release()}
 if _,_,ok:=h.subscribe("a");ok{t.Fatal("limit bypass")}
 done();done();if h.total!=4{t.Fatalf("release count %d",h.total)}
}
