"""Keep English manager resources independent of host apps."""
def install(first,second,third):
    enum=first/'lo1.smali'
    enum.write_text(enum.read_text().replace('"es"','"en"'))
    sync=first/'io/github/offlineglass/hook/TargetAppLanguageSync.smali'
    # Manager translations must never write a host application's locale.
    from app_fixes import replace_body
    replace_body(sync,'apply(Landroid/content/Context;Ljava/lang/String;Lkp0;Z)V',
                 "    .locals 0\n    return-void")
    return
