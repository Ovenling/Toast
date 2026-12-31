package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.model.SignSnapshot

/** Failure carries the untouched draft snapshot; only a successful final proof permits Display. */
data class AdmissionResult(val sign: SignSnapshot,val revision: Long,val layout: VerifiedLayout?,val failure: FitResult.Rejected?,val warnsSmallType: Boolean) {
    val canShow: Boolean get()=layout!=null && failure==null
}
/** Current input only. The retained owner stores proofs, never a fitter, measurer or worker.
 * Activity-retained callers must resolve the layouts' fonts from application context. */
class CurrentSignProofs {
    internal data class Target(val request:FitRequest,val layout:VerifiedLayout)
    internal data class Current(val request:FitRequest,val minima:List<VerifiedLayout>,val targets:List<Target>)
    internal class Owner(val current:Current?)
    internal val owner=java.util.concurrent.atomic.AtomicReference(Owner(null))
    /** Invalidates immediately without waiting for an interrupted shaping/raster worker. */
    fun forget() { owner.set(Owner(null)) }
}

class SignAdmission(private val fitter: SignFitter,private val proofs:CurrentSignProofs) {
    constructor(fitter:SignFitter):this(fitter,CurrentSignProofs())
    private val owner get()=proofs.owner
    fun forget()=proofs.forget()
    /** A nonblocking read of a complete current-input proof for a remounted preview.
     * Never starts a fit, waits for the worker, or treats a different viewport/context as proven.
     */
    fun current(request: FitRequest): AdmissionResult? {
        if(request.viewport.orientationDegrees !in listOf(0,90,180,270)) return null
        val value=owner.get().current ?: return null
        if(value.request.fontScale!=request.fontScale || value.request.density!=request.density ||
            value.request.localeTags!=request.localeTags) return null
        val target=value.targets.firstOrNull {
            it.layout.matches(request.sign) && it.request.viewport.textRectPx==request.viewport.textRectPx &&
                it.request.viewport.inkLimitRectPx==request.viewport.inkLimitRectPx
        } ?: return null
        val layout=target.layout.atRevision(request.revision,request.viewport.orientationDegrees)
        return AdmissionResult(request.sign,request.revision,layout,null,
            layout.warnsSmallType || value.minima.any { it.warnsSmallType })
    }
    @Synchronized fun evaluate(request: FitRequest,prepared:SignLayoutCandidate?=null): AdmissionResult {
        if(Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException("Obsolete admission")
        if(request.viewport.orientationDegrees !in listOf(0,90,180,270)) {
            forget()
            return AdmissionResult(request.sign,request.revision,null,
                FitResult.Rejected(FitFailure.UnsafeGeometry,"The current text orientation is invalid."),false)
        }
        val snapshot=owner.get()
        val previous=snapshot.current?.takeIf { value ->
            value.targets.firstOrNull()?.layout?.matches(request.sign)==true && value.request.fontScale==request.fontScale &&
                value.request.density==request.density && value.request.localeTags==request.localeTags
        }
        previous?.takeIf { prepared==null }?.let { value ->
            // Orientation is a placement transform. Equal LOCAL proof rectangles need no new
            // shaping/raster work; only the new frame's orientation/revision ownership changes.
            value.targets.firstOrNull { target ->
                target.request.viewport.textRectPx==request.viewport.textRectPx &&
                    target.request.viewport.inkLimitRectPx==request.viewport.inkLimitRectPx
            }?.let { target ->
                val layout=target.layout.atRevision(request.revision,request.viewport.orientationDegrees)
                return AdmissionResult(request.sign,request.revision,layout,null,
                    layout.warnsSmallType || value.minima.any { it.warnsSmallType }).also {
                    owner.compareAndSet(snapshot,CurrentSignProofs.Owner(value.copy(request=request)))
                }
            }
        }
        // Drop a different input before shaping. Current-input proofs survive a cancelled resize;
        // a concurrent forget replaces this owner and fences this worker’s cache publication.
        val measuring=CurrentSignProofs.Owner(previous)
        val owns=owner.compareAndSet(snapshot,measuring)
        val primary=if(prepared==null) fitter.fit(request) else fitter.fitPrepared(request,prepared)
        val minimumResults=previous?.minima?.map(FitResult::Fits) ?: admissionTargets(request).drop(1).map { fitter.fitForAdmission(it) }
        val results=listOf(primary)+minimumResults
        val failedIndex=results.indexOfFirst { it is FitResult.Rejected }
        if(failedIndex>=0) {
            val failure=results[failedIndex] as FitResult.Rejected
            val detail=when(failedIndex) {
                1 -> "At the required 200 × 120 dp text area: ${failure.detail}"
                2 -> "At the required 120 × 200 dp text area: ${failure.detail}"
                else -> failure.detail
            }
            return AdmissionResult(request.sign,request.revision,null,failure.copy(detail=detail),false)
        }
        val layouts=results.map { (it as FitResult.Fits).layout }
        return AdmissionResult(request.sign,request.revision,layouts.first(),null,layouts.any { it.warnsSmallType })
            .also {
                // At most four local targets for this same input (normally portrait/landscape).
                // Replacing the text/context drops the whole bounded set before fitting.
                val targets=(listOf(CurrentSignProofs.Target(request,layouts.first()))+previous?.targets.orEmpty())
                    .distinctBy { it.request.viewport.textRectPx to it.request.viewport.inkLimitRectPx }.take(4)
                if(owns) owner.compareAndSet(measuring,CurrentSignProofs.Owner(CurrentSignProofs.Current(request,layouts.drop(1),targets)))
            }
    }
}
internal fun admissionTargets(request: FitRequest): List<FitRequest> {
    val effect=effectAllowancePx(request.sign.theme.layout,request.density)
    return listOf(request)+listOf(200f to 120f,120f to 200f).mapIndexed { index,(w,h) ->
        val width=w*request.density; val height=h*request.density
        request.copy(viewport=SafeViewport(Rect(effect,effect,width+effect,height+effect),Rect(0f,0f,width+2*effect,height+2*effect),index*90))
    }
}

/** Wrap in observable UI state at the composition root. begin() runs before launching the fit job. */
class VerifiedLayoutPublication {
    private val publisher=RevisionPublisher<VerifiedLayout>()
    private var request: FitRequest?=null
    val visible: VerifiedLayout? get()=publisher.visible
    @Synchronized fun begin(next: FitRequest) {
        publisher.begin(next.revision) { old ->
            old.isCompatibleWith(next)
        }
        request=next
    }
    @Synchronized fun publish(result: AdmissionResult): Boolean {
        val current=request ?: return false
        if(result.revision!=current.revision || result.sign!=current.sign) return false
        return publisher.publish(result.revision,result.layout?.takeIf { result.canShow && it.revision==current.revision && it.matches(current.sign) })
    }
}

/** Revalidate a complete original proof without claiming that replacement fitting has finished. */
internal fun VerifiedLayout.isCompatibleWith(next: FitRequest): Boolean =
    matches(next.sign) && density.density==next.density && density.fontScale==next.fontScale && localeTags==next.localeTags &&
        orientationDegrees==next.viewport.orientationDegrees && supportsMinimum(next.viewport.textRectPx,next.density) &&
        next.viewport.inkLimitRectPx.encloses(inkBoundsPx) && next.viewport.textRectPx.encloses(textRectPx)
